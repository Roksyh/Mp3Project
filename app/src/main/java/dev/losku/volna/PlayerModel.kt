package dev.losku.volna

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class PlayerModel(application: Application) : AndroidViewModel(application), Player.Listener {
    private val app = application as Volna
    private val prefs = app.prefs
    private val mutex = Mutex()
    var access by mutableStateOf(app.canReadAudio())
    var asked by mutableStateOf(prefs.getBoolean("askedMusic",false))
    var scanVersion by mutableIntStateOf(0)
    var scanning by mutableStateOf(false)
    var scanStatus by mutableStateOf("Автопоиск при открытии")
    fun markAsked() {
        asked=true
        prefs.edit().putBoolean("askedMusic",true).apply()
    }

    suspend fun refreshMusic() {
        mutex.withLock {
            scanning=app.canReadAudio()
            scanStatus="Ищу MP3…"
            try {
                val (count,updated)=withContext(Dispatchers.IO) { app.db.scan() to app.db.read() }
                library=updated
                scanStatus="Автоматически добавлено · $count"
                if(currentId?.startsWith("device-")==true && current==null) {
                    player?.clearMediaItems()
                    full=false
                }
                restore()
            } catch(e: CancellationException) {
                throw e
            } catch(e: Exception) {
                scanStatus="Не удалось обновить. Повторить"
            } finally { scanning=false }
        }
    }
    var library by mutableStateOf(Library())
        private set
    var loading by mutableStateOf(true)
    var importing by mutableStateOf("")
    var tab by mutableIntStateOf(0)
    var listId by mutableStateOf<String?>(null)
    var playingListId by mutableStateOf<String?>(prefs.getString("last_list", null))
        private set
    var full by mutableStateOf(false)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var sheet by mutableStateOf("")
    var target by mutableStateOf<Entry?>(null)
    var draft by mutableStateOf(Entry())
    private var initialTrack: String? = null
    var pick by mutableStateOf("")
    var imageBusy by mutableStateOf(false)
    var wallpapers by mutableStateOf(
        prefs.getString("walls", null)
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?: listOfNotNull(prefs.getString("wall", null))
    )
    var wallInterval by mutableIntStateOf(prefs.getInt("wall_sec", 30))
    var wallIndex by mutableIntStateOf(0)
    val currentWallpaper: String?
        get() = wallpapers.getOrNull(wallIndex.coerceIn(0, (wallpapers.size - 1).coerceAtLeast(0)))
    var dim by mutableFloatStateOf(prefs.getFloat("dim", .42f))
    var uiHue by mutableIntStateOf(prefs.getInt("ui_hue", SUNSET).takeIf { it in GRAPHITE..360 } ?: SUNSET)

    fun saveHue() {
        prefs.edit().putInt("ui_hue", uiHue).apply()
    }
    var resume by mutableStateOf(prefs.getBoolean("resume", true))
    var animations by mutableStateOf(prefs.getBoolean("motion", true))
    var ecoAuto by mutableStateOf(prefs.getBoolean("eco_auto", true))
    var jump by mutableIntStateOf(prefs.getInt("jump", 15))
    var tone by mutableStateOf(app.tone)
    var speed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
    var currentId by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(0)
    var player by mutableStateOf<MediaController?>(null)
        private set
    val current get() = library.byId[currentId]
    val playlist get() = library.byId[listId]
    private val future = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()

    init {
        viewModelScope.launch {
            mutex.withLock {
                library = withContext(Dispatchers.IO) { app.db.read() }
                loading = false
                restore()
            }
        }
        future.addListener({
            if (!future.isCancelled) runCatching {
                val p = future.get()
                player = p
                p.addListener(this)
                sync(p)
                restore()
            }.onFailure { message("Не удалось подключиться к плееру") }
        }, app.mainExecutor)
    }

    private fun restore() {
        val p = player ?: return
        if (loading || p.mediaItemCount != 0) return
        val last = library.byId[prefs.getString("last", null)] ?: return
        val listTracks = playingListId?.let { id -> library.tracks(id) }?.takeIf { last in it }
        if (listTracks == null) playingListId = null
        val queue = listTracks ?: library.entries.filter { it.category == last.category }
        val position = if (last.category == 2 && !resume) 0L else prefs.getLong("pos", 0)
        p.setMediaItems(queue.map { media(it) }, queue.indexOf(last), position)
    }

    private fun sync(p: Player) {
        currentId = p.currentMediaItem?.mediaId
        playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        speed = p.playbackParameters.speed
    }

    override fun onEvents(player: Player, events: Player.Events) = sync(player)
    override fun onPlayerError(error: PlaybackException) {
        player?.pause()
        message("Не удалось воспроизвести файл. Проверьте формат и доступ к нему.")
    }

    override fun onCleared() {
        player?.removeListener(this)
        MediaController.releaseFuture(future)
    }

    private fun media(e: Entry) = MediaItem.Builder().setMediaId(e.id).setUri(e.uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(e.title).setArtist(e.artist)
                .setIsPlayable(true).setIsBrowsable(false).build()
        ).build()

    fun play(queue: List<Entry>, index: Int, fromListId: String? = listId) {
        val p = player ?: return message("Плеер ещё запускается")
        val item = queue.getOrNull(index) ?: return
        playingListId = fromListId
        prefs.edit().putString("last_list", fromListId).apply()
        val pos = if (item.category == 2 && resume) {
            if (item.id == currentId) p.currentPosition else prefs.getLong("pos_" + item.id, 0L)
        } else 0L
        p.setMediaItems(queue.map { media(it) }, index, pos)
        p.prepare()
        p.play()
        full = true
    }

    fun toggle() {
        val p = player ?: return
        if (playing) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition()
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    fun skip(seconds: Int) {
        val p = player ?: return
        val end = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        p.seekTo((p.currentPosition + seconds * 1000L).coerceIn(0L, end))
    }

    fun adjustSpeed(value: Float) {
        speed = value
        prefs.edit().putFloat("speed", value).apply()
        player?.setPlaybackSpeed(value)
    }

    fun adjustTone(value: Tone) {
        tone = value
        app.tone = value
        val edit = prefs.edit().putBoolean("eq", value.enabled)
        value.gains.forEachIndexed { index, gain -> edit.putInt("band$index", gain) }
        edit.apply()
    }

    fun toggleAnimations() {
        animations = !animations
        settings()
    }

    fun settings() = prefs.edit()
        .putFloat("dim", dim)
        .putBoolean("resume", resume)
        .putBoolean("motion", animations)
        .putBoolean("eco_auto", ecoAuto)
        .putInt("jump", jump)
        .putString("walls", wallpapers.joinToString("\n"))
        .putInt("wall_sec", wallInterval)
        .remove("wall")
        .apply()

    fun message(value: String) = Toast.makeText(app, value, Toast.LENGTH_LONG).show()

    private fun change(action: suspend Catalog.() -> Unit) = viewModelScope.launch {
        mutex.withLock {
            try {
                library = withContext(Dispatchers.IO) { app.db.action(); app.db.read() }
            } catch (e: Exception) {
                message("Изменения не сохранены. Проверьте доступ и свободное место.")
            }
        }
    }

    fun openEditor(entry: Entry = Entry()) {
        initialTrack = if (sheet == "select" && entry.playlist) target?.id else null
        draft = entry
        sheet = "edit"
    }

    fun closeEditor() {
        val old = library.byId[draft.id]
        discard(draft.cover, old?.cover)
        discard(draft.wallpaper, old?.wallpaper)
        sheet = ""
    }

    private fun discard(path: String?, keep: String?) {
        if (path != null && path != keep) viewModelScope.launch(Dispatchers.IO) { File(path).delete() }
    }

    fun commit() {
        val edited = draft.copy(title = draft.title.trim(), artist = draft.artist.trim())
        val old = library.byId[edited.id]
        val first = initialTrack
        change {
            save(edited)
            if (first != null) membership(edited.id, first, true)
            discard(old?.cover, edited.cover)
            discard(old?.wallpaper, edited.wallpaper)
        }
        if (currentId == edited.id) player?.let { it.replaceMediaItem(it.currentMediaItemIndex, media(edited)) }
        sheet = ""
    }

    fun remove(e: Entry) {
        if (listId == e.id) listId = null
        if (playingListId == e.id) {
            playingListId = null
            prefs.edit().remove("last_list").apply()
        }
        if (currentId == e.id) full = false
        player?.let { p ->
            val idx = (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == e.id }
            if (idx != null) p.removeMediaItem(idx)
        }
        change { remove(e) }
        sheet = ""
    }

    fun member(list: String, track: String, add: Boolean) { change { membership(list, track, add) } }

    fun image(path: String?) {
        val old = library.byId[draft.id]
        when (pick) {
            "cover" -> { discard(draft.cover, old?.cover); draft = draft.copy(cover = path) }
            "background" -> { discard(draft.wallpaper, old?.wallpaper); draft = draft.copy(wallpaper = path) }
            "wall" -> if (path != null) {
                wallpapers = wallpapers + path
                wallIndex = wallpapers.lastIndex
                settings()
            }
        }
    }

    fun removeWallpaper(path: String) {
        discard(path, null)
        wallpapers = wallpapers - path
        wallIndex = if (wallpapers.isEmpty()) 0 else wallIndex.coerceAtMost(wallpapers.lastIndex)
        settings()
    }

    fun loadImage(uri: Uri) = viewModelScope.launch {
        imageBusy = true
        val targetPick = pick
        val targetSheet = sheet
        try {
            val saved = withContext(Dispatchers.IO) {
                app.picture(checkNotNull(app.contentResolver.openInputStream(uri)))
            }
            if (sheet == targetSheet) {
                pick = targetPick
                image(saved)
            } else {
                discard(saved, null)
            }
        } catch (e: Exception) {
            message(if (e is IllegalArgumentException) e.message ?: "Проверьте размер файла" else "Не удалось открыть изображение")
        } finally { imageBusy = false }
    }

    var spotifyProgress by mutableStateOf("")

    fun importSpotify(url: String) {
        if (importing.isNotEmpty()) return
        if (url.isBlank()) return message("Введите ссылку Spotify")
        val category = tab.takeUnless { it == 1 } ?: 0
        importing = "Загрузка из Spotify…"
        spotifyProgress = "Подключение к Spotify…"
        viewModelScope.launch {
            try {
                val res = SpotifyImporter.importUrl(app, url, category) { current, total, name ->
                    spotifyProgress = "Скачивание $current из $total\n$name"
                }
                mutex.withLock {
                    library = withContext(Dispatchers.IO) { app.db.read() }
                }
                if (res.tracksImported == 0) {
                    message(res.errors.firstOrNull() ?: "Не удалось импортировать из Spotify")
                } else {
                    val pTitle = res.playlistTitle?.let { "«$it» " } ?: ""
                    val failed = if (res.errors.isEmpty()) "" else " · Ошибок ${res.errors.size}"
                    message("Импортировано $pTitle: ${res.tracksImported} треков$failed")
                    if (sheet == "spotify") sheet = ""
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(e.message ?: "Не удалось импортировать из Spotify")
            } finally {
                importing = ""
                spotifyProgress = ""
            }
        }
    }

    fun importAudio(files: List<Uri>, tree: Uri? = null) {
        if (importing.isNotEmpty()) return
        val category = tab.takeUnless { it == 1 } ?: 0
        importing = "Читаю файлы…"
        sheet = ""
        change {
            try {
                val sources = tree?.let { audioIn(it) } ?: files
                val known = library.entries.mapNotNull { it.uri }.mapTo(hashSetOf()) { documentKey(Uri.parse(it)) }
                known.addAll(visibleDeviceKeys())
                var count = 0
                var failed = 0
                sources.forEachIndexed { i, uri ->
                    if (i % 8 == 0) withContext(Dispatchers.Main) { importing = "Добавляю ${i + 1} из ${sources.size}" }
                    if (known.add(documentKey(uri))) runCatching { import(uri, category, tree == null) }
                        .onSuccess { count++ }.onFailure { failed++ }
                }
                withContext(Dispatchers.Main) {
                    message("Добавлено $count   ·   Повторов ${sources.size - count - failed}   ·   Ошибок $failed")
                }
            } finally { withContext(Dispatchers.Main) { importing = "" } }
        }
    }

}
