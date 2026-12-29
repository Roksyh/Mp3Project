package dev.losku.volna

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.decode.DataSource
import coil.request.Options
import coil.ImageLoader
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.graphics.ImageDecoder
import java.nio.ByteBuffer

// Load only visible covers through Coil. A missing thumbnail uses the normal fallback.
data class DeviceCover(val uri: Uri,val default: Int)

object DeviceCoverFetcher : Fetcher.Factory<DeviceCover> {
    override fun create(data: DeviceCover, options: Options, imageLoader: ImageLoader) = Fetcher {
        val context=options.context
        val bitmap=if(Build.VERSION.SDK_INT>=29) {
            context.contentResolver.loadThumbnail(data.uri,android.util.Size(640,640),null)
        } else {
            val meta=MediaMetadataRetriever()
            val bytes=try {
                meta.setDataSource(context,data.uri)
                checkNotNull(meta.embeddedPicture)
            } finally { meta.release() }
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder,info,_ ->
                decoder.setTargetSampleSize((maxOf(info.size.width,info.size.height)/640).coerceAtLeast(1))
            }
        }
        DrawableResult(BitmapDrawable(context.resources,bitmap),true,DataSource.DISK)
    }
}

val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

fun Context.canReadAudio() = checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

@Composable
fun ObserveDeviceMusic(vm: PlayerModel) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.access = it
        vm.scanVersion++
    }
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        vm.access = context.canReadAudio()
        if (!vm.access && !vm.asked) {
            vm.markAsked()
            request.launch(audioPermission)
        }
    }
    var changed by remember { mutableIntStateOf(0) }
    DisposableEffect(resumed, vm.access) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changed++ }
        }
        if (resumed && vm.access) {
            val volumes=mutableSetOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            if(Build.VERSION.SDK_INT>=29) {
                MediaStore.getExternalVolumeNames(context).forEach { volumes.add(MediaStore.Audio.Media.getContentUri(it)) }
            }
            volumes.forEach { context.contentResolver.registerContentObserver(it,true,observer) }
        }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    LaunchedEffect(resumed,vm.access,vm.scanVersion,changed) {
        if (!resumed) return@LaunchedEffect
        if (changed>0) delay(850)
        vm.refreshMusic()
    }
}

@Composable
fun ScanOption(vm: PlayerModel) {
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.access = it
        vm.scanVersion++
    }
    Option(Icons.Rounded.LibraryMusic, if(vm.access) "Обновить список MP3" else "Найти MP3 на устройстве",
        if(vm.access) vm.scanStatus else "Разрешите доступ к аудио для автопоиска") {
        when {
            context.canReadAudio() -> { vm.access=true; vm.scanVersion++ }
            (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(audioPermission)==true -> request.launch(audioPermission)
            else -> context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.packageName)))
        }
    }
}

// Use the same keys for MediaStore, the system document picker and selected folders.
fun documentKey(uri: Uri): String {
    if(uri.authority == MediaStore.AUTHORITY) return "audio:" + uri.lastPathSegment
    val id=runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return uri.toString()
    return when (uri.authority) {
        "com.android.providers.media.documents" -> id
        "com.android.externalstorage.documents" -> id.lowercase()
        "com.android.providers.downloads.documents" -> if(id.startsWith("msf:")) "file:"+id.substringAfter(':') else uri.toString()
        else -> uri.authority + ":" + id
    }
}

data class DeviceSong(val entry: Entry, val keys: Set<String>)

fun Context.deviceSongs(): List<DeviceSong> {
    val audio=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols=mutableListOf("_id","_display_name","title","artist","duration")
    if(Build.VERSION.SDK_INT>=29) cols.addAll(listOf("volume_name","relative_path")) else cols.add("_data")
    val where = "(_display_name LIKE ? OR mime_type = ?)" +
        (if(Build.VERSION.SDK_INT>=29) " AND is_pending=0" else "") +
        (if(Build.VERSION.SDK_INT>=30) " AND is_trashed=0" else "")
    return checkNotNull(contentResolver.query(audio,cols.toTypedArray(),where,
        arrayOf("%.mp3","audio/mpeg"),"title COLLATE NOCASE ASC")).use { c ->
        buildList {
            while(c.moveToNext()) {
                val id=c.getLong(0)
                val name=c.getString(1).orEmpty()
                if(name.contains('.') && !name.endsWith(".mp3",true)) continue
                val uri=ContentUris.withAppendedId(audio,id)
                val keys=mutableSetOf("audio:$id","file:$id")
                if(Build.VERSION.SDK_INT>=29) {
                    val volume=c.getString(5).let { if(it=="external_primary") "primary" else it }
                    keys.add(("$volume:"+c.getString(6).orEmpty()+name).lowercase())
                } else {
                    val path=c.getString(5).orEmpty()
                    keys.add(path.replace("/storage/emulated/0/","primary:").lowercase())
                }
                val track=Entry(id="device-$id",uri=uri.toString(),category=0,
                    title=c.getString(2)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.'),
                    artist=c.getString(3).orEmpty().takeUnless { it=="<unknown>" }.orEmpty(),
                    duration=c.getLong(4))
                add(DeviceSong(track,keys))
            }
        }
    }
}
