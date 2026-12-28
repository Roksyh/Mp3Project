@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package dev.losku.volna

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.*
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.nio.ByteBuffer

class ToneProcessor(private val app: Volna) : BaseAudioProcessor() {
    private var applied: Tone? = null
    private var bank: FilterBank? = null
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        bank = null
        applied = null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Media3 uses the same EMPTY_BUFFER sentinel for input and unallocated output.
        if (!inputBuffer.hasRemaining()) return
        val tone = app.tone
        val channels = inputAudioFormat.channelCount
        if (tone != applied) {
            bank = FilterBank(inputAudioFormat.sampleRate, channels, tone)
            applied = tone
        }
        val filter = checkNotNull(bank)
        val out = replaceOutputBuffer(inputBuffer.remaining())
        if (filter.bypass) out.put(inputBuffer)
        else while (inputBuffer.hasRemaining()) {
            for (ch in 0 until channels) out.putShort(filter.process(inputBuffer.short, ch))
        }
        out.flip()
    }
}

class PlaybackService : MediaSessionService() {
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer
    private val app get() = application as Volna
    private val handler = Handler(Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            if (player.isPlaying) {
                save()
                handler.postDelayed(this, 5000)
            }
        }
    }

    private fun save() {
        val item = player.currentMediaItem ?: return
        val pos = if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition
        app.prefs.edit().putString("last", item.mediaId).putLong("pos", pos)
            .putLong("pos_" + item.mediaId, pos).apply()
    }

    override fun onCreate() {
        super.onCreate()
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                                        enableAudioTrackPlaybackParams: Boolean) =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(ToneProcessor(app))).build()
        }
        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.setPlaybackSpeed(app.prefs.getFloat("speed", 1f))
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.removeCallbacks(checkpoint)
                if (isPlaying) handler.post(checkpoint) else save()
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo, reason: Int) {
                val old = oldPosition.mediaItem?.mediaId
                if (old != null && old != newPosition.mediaItem?.mediaId) {
                    val pos = if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else oldPosition.positionMs
                    app.prefs.edit().putLong("pos_" + old, pos).apply()
                }
                save()
            }
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        save()
        handler.removeCallbacksAndMessages(null)
        session.release()
        player.release()
        super.onDestroy()
    }
}
