package dev.losku.volna

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import java.io.*
import kotlin.math.*

// One spectral-change fingerprint per 100 ms. Average samples into 8 kHz mono.
class SpectralPrint {
    private val bins = DoubleArray(32) { 2*cos(2*PI*(200+it*95)/8000) }
    private val first = DoubleArray(32)
    private val second = DoubleArray(32)
    private val last = DoubleArray(32)
    private var phase = 0
    private var total = 0.0
    private var count = 0
    private var n = 0
    private var ready = false
    val prints = ArrayList<Int>()

    fun sample(value: Double, rate: Int) {
        total += value
        count++
        phase += 8000
        if(phase < rate) return
        phase -= rate
        val x = total / count
        total=0.0
        count=0
        for(i in bins.indices) {
            val next = x + bins[i]*first[i] - second[i]
            second[i]=first[i]
            first[i]=next
        }
        if(++n != 800) return
        n=0
        var bits=0
        var previous=0.0
        for(i in bins.indices) {
            val a=first[i]
            val b=second[i]
            val energy=ln(1.0+max(0.0,a*a+b*b-bins[i]*a*b))
            val delta = energy-last[i]
            if(i>0 && delta>previous) bits = bits or (1 shl (i-1))
            previous=delta
            last[i]=energy
            first[i]=0.0
            second[i]=0.0
        }
        if(ready) prints.add(bits)
        ready=true
    }
}

// Small competitive layer. The winning neuron learns a local prototype.
// Used alongside time-aligned bit agreement to reject unrelated recordings.
class Codebook(val weights: Array<FloatArray> = Array(24) { FloatArray(31) }) {
    fun winner(bits: Int): Int {
        var best = Float.NEGATIVE_INFINITY
        var index = 0
        for(i in weights.indices) {
            val w = weights[i]
            var activation=0f
            for(j in w.indices) activation += if(bits and (1 shl j)!=0) w[j] else -w[j]
            if(activation>best) { best=activation;index=i }
        }
        return index
    }

    fun train(samples: IntArray) {
        require(samples.size>=80)
        for(i in weights.indices) update(i,samples[i*samples.size/weights.size],1f)
        repeat(3) { epoch ->
            for(bits in samples) update(winner(bits),bits,.12f/(epoch+1))
        }
    }

    private fun update(i: Int,bits: Int,step: Float) {
        val w = weights[i]
        var norm=0f
        for(j in w.indices) {
            val input = if(bits and (1 shl j)!=0) .18f else -.18f
            w[j] += step*(input-w[j])
            norm+=w[j]*w[j]
        }
        val scale = sqrt(norm).coerceAtLeast(.0001f)
        for(j in w.indices) w[j] /= scale
    }

    fun score(samples: IntArray, probe: IntArray): Double {
        if(probe.size<50 || probe.toSet().size<16 || samples.size<probe.size) return 0.0
        var best=0
        var offset=0
        for(i in 0..samples.size-probe.size) {
            var hits=0
            for(j in probe.indices) hits+=31-Integer.bitCount(samples[i+j] xor probe[j])
            if(hits>best) {best=hits;offset=i}
        }
        val agreement = best/(31.0*probe.size)
        if(agreement<.57) return 0.0
        val classes = probe.indices.count { winner(samples[offset+it])==winner(probe[it]) }
        return agreement*.94 + .06*classes/probe.size
    }
}

private suspend fun decode(ctx: Context, uri: Uri): IntArray {
    val ex = MediaExtractor()
    try {
        ex.setDataSource(ctx,uri,null)
        val index=(0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true }
        ex.selectTrack(index)
        val format=ex.getTrackFormat(index)
        val codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format,null,null,0)
            codec.start()
            val info=MediaCodec.BufferInfo()
            val feature=SpectralPrint()
            var eof=false
            var idle=0
            var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            while(feature.prints.size<36000) {
                currentCoroutineContext().ensureActive()
                if(!eof) {
                    val id=codec.dequeueInputBuffer(5000)
                    if(id>=0) {
                        val bytes=ex.readSampleData(codec.getInputBuffer(id)!!,0)
                        eof=bytes<0
                        codec.queueInputBuffer(id,0,bytes.coerceAtLeast(0),ex.sampleTime.coerceAtLeast(0),
                            if(eof) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if(!eof) ex.advance()
                    }
                }
                val id=codec.dequeueOutputBuffer(info,5000)
                if(id==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val actual=codec.outputFormat
                    rate=actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels=actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    require(!actual.containsKey(MediaFormat.KEY_PCM_ENCODING) ||
                        actual.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT)
                } else if(id>=0) {
                    idle=0
                    val buffer=codec.getOutputBuffer(id)!!.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    while(buffer.remaining()>=2*channels) {
                        var sum=0
                        repeat(channels) { sum+=buffer.short }
                        feature.sample(sum.toDouble()/channels,rate)
                    }
                    codec.releaseOutputBuffer(id,false)
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else check(++idle<1200)
            }
            return feature.prints.toIntArray()
        } finally { codec.release() }
    } finally { ex.release() }
}

@SuppressLint("MissingPermission")
private suspend fun listen(): List<IntArray> {
    val rate=16000
    val mono=AudioFormat.CHANNEL_IN_MONO
    val pcm=AudioFormat.ENCODING_PCM_16BIT
    val mic=AudioRecord(MediaRecorder.AudioSource.MIC,rate,mono,pcm,
        maxOf(8192,AudioRecord.getMinBufferSize(rate,mono,pcm)))
    try {
        mic.startRecording()
        val block=ShortArray(1600)
        // The microphone and the file decoder start at unrelated frame boundaries.
        val probes=List(4) { SpectralPrint() }
        var frames=0
        while(probes.last().prints.size<70) {
            currentCoroutineContext().ensureActive()
            val n=mic.read(block,0,block.size)
            check(n>0)
            for(i in 0 until n) {
                for(j in probes.indices) if(frames>=j*400) probes[j].sample(block[i].toDouble(),rate)
                frames++
            }
        }
        return probes.map { it.prints.toIntArray() }
    } finally { mic.release() }
}

private fun storePrint(file: File, data: IntArray) {
    val net=Codebook()
    net.train(data)
    val part=File(file.path+".tmp")
    try {
        DataOutputStream(part.outputStream().buffered()).use { out ->
            net.weights.forEach { row -> row.forEach { out.writeFloat(it) } }
            out.writeInt(data.size)
            data.forEach { out.writeInt(it) }
        }
        check(part.renameTo(file))
    } finally { part.delete() }
}

private fun similarity(file: File, probes: List<IntArray>): Double =
    DataInputStream(file.inputStream().buffered()).use { input ->
        val net=Codebook()
        net.weights.forEach { row -> for(i in row.indices) row[i]=input.readFloat() }
        val size=input.readInt()
        require(size in 80..36000)
        val samples=IntArray(size) { input.readInt() }
        probes.maxOf { net.score(samples,it) }
    }

@Composable
fun RecognitionPanel(vm: PlayerModel) {
    val ctx=LocalContext.current.applicationContext
    val folder=remember { File(ctx.filesDir,"recognition") }
    val songs=remember(vm.library) { vm.library.entries.filter { it.category==0 } }
    val owner=LocalLifecycleOwner.current
    val state by owner.lifecycle.currentStateFlow.collectAsState()
    val scope=rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Entry?>(null) }
    var indexed by remember { mutableIntStateOf(0) }
    fun file(song: Entry) = File(folder,song.id)
    LaunchedEffect(job,songs) {
        indexed=withContext(Dispatchers.IO) { songs.count { file(it).exists() } }
    }
    LaunchedEffect(state) {
        if(!state.isAtLeast(Lifecycle.State.STARTED)) job?.cancel()
    }
    fun work(action: suspend () -> Unit) {
        if(job!=null) return
        result=null
        job=scope.launch {
            try { action() }
            catch(e: CancellationException) { message="Остановлено";throw e }
            catch(e: Exception) { message="Проверьте доступ к файлам и микрофону" }
            finally { job=null }
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(!granted) message="Разрешите доступ к микрофону для распознавания"
        else if(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) work {
            vm.player?.pause()
            message="Слушаю около 7 секунд…"
            val probe=withContext(Dispatchers.IO) { listen() }
            message="Сравниваю с медиатекой…"
            val top=withContext(Dispatchers.Default) {
                songs.mapNotNull { song ->
                    ensureActive()
                    if(file(song).exists()) song to similarity(file(song),probe) else null
                }.sortedByDescending { it.second }.take(2)
            }
            val best=top.firstOrNull()
            if(best!=null && best.second>.56 && best.second-(top.getOrNull(1)?.second ?: 0.0)>.015) {
                result=best.first
                message="Возможное совпадение"
            } else message="Нет уверенного совпадения. Попробуйте ближе к источнику."
        }
    }
    Heading("Узнать трек")
    Text("Экспериментальный поиск по своим песням. На устройстве создаются звуковые отпечатки и обучается небольшая сеть. Запись микрофона не сохраняется.",color=muted)
    Text("В базе $indexed из ${songs.size} песен")
    if(message.isNotEmpty()) Text(message,color=accent)
    if(job!=null) {
        LinearProgressIndicator()
        TextButton(onClick={job?.cancel()}) { Text("Остановить") }
    } else {
        result?.let { song -> LightButton(song.title) { vm.sheet="";vm.play(listOf(song),0,null) } }
        if(indexed>0) LightButton("Слушать микрофон") { permission.launch(Manifest.permission.RECORD_AUDIO) }
        if(songs.isNotEmpty()) OutlinedButton(onClick={ work {
            var failed=0
            withContext(Dispatchers.IO) { folder.mkdirs() }
            songs.forEachIndexed { i,song ->
                message="Подготовка ${i+1} из ${songs.size}"
                try {
                    withContext(Dispatchers.Default) {
                        if(!file(song).exists()) storePrint(file(song),decode(ctx,Uri.parse(song.uri)))
                    }
                } catch(e: CancellationException) {throw e}
                catch(e: Exception) {failed++}
            }
            message="Готово. Пропущено $failed"
        } }) { Text("Подготовить новые песни") }
        TextButton(onClick={ work {
            withContext(Dispatchers.IO) { folder.listFiles()?.forEach { it.delete() } }
            message="База удалена"
        } }) { Text("Удалить базу и модель") }
        Text("Для подготовки оставьте это окно открытым. Обрабатывается первый час каждой песни.",color=muted)
    }
}
