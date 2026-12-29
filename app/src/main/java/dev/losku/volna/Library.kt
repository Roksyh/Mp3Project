package dev.losku.volna

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import java.io.File
import java.io.InputStream
import java.util.UUID

val categories = listOf("Песни", "Плейлисты", "Аудиокниги", "Остальное")
val fallback = listOf(R.drawable.ridge0, R.drawable.ridge1, R.drawable.ridge2, R.drawable.ridge3, R.drawable.ridge4)

data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val uri: String? = null,
    val category: Int = 1,
    val title: String = "",
    val artist: String = "",
    val duration: Long = 0,
    val description: String = "",
    val cover: String? = null,
    val wallpaper: String? = null,
    val embedded: String? = null
) {
    val playlist get() = category == 1
    val automatic get() = id.startsWith("device-")
    val artwork: Any get() {
        val default = fallback[Math.floorMod(id.hashCode(),fallback.size)]
        return (cover ?: embedded)?.let { File(it) }
            ?: if(automatic && uri!=null) DeviceCover(Uri.parse(uri),default) else default
    }
}

data class Library(val entries: List<Entry> = emptyList(), val members: Map<String,List<String>> = emptyMap()) {
    val byId = entries.associateBy { it.id }
    val playlists = entries.filter { it.playlist }
    fun tracks(id: String) = members[id].orEmpty().mapNotNull { byId[it] }
}

class Volna : Application(), ImageLoaderFactory {
    val prefs by lazy { getSharedPreferences("player", MODE_PRIVATE) }
    val db by lazy { Catalog(this) }
    @Volatile var tone = Tone()
    override fun onCreate() {
        super.onCreate()
        tone = Tone(prefs.getBoolean("eq", false), frequencies.indices.map { prefs.getInt("band$it", 0) })
    }

    override fun newImageLoader() = ImageLoader.Builder(this)
        .components { add(ImageDecoderDecoder.Factory()); add(DeviceCoverFetcher) }.crossfade(240).build()

    fun picture(input: InputStream): String {
        val file = File(filesDir, UUID.randomUUID().toString())
        try {
            input.use { source ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(32768)
                    var size = 0
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= 12 * 1024 * 1024) { "Размер изображения больше 12 МБ" }
                        out.write(buffer, 0, count)
                    }
                }
            }
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                require(info.mimeType in setOf("image/jpeg","image/png","image/webp","image/gif")) {
                    "Выберите JPEG, PNG, WebP или GIF"
                }
                val animated = info.isAnimated || info.mimeType == "image/gif"
                if (animated) require(file.length() <= 8 * 1024 * 1024 && w.toLong()*h <= 2_100_000 && maxOf(w,h) <= 2048) {
                    "Для анимации максимум 8 МБ, 2,1 Мп и 2048 пикселей по стороне"
                } else require(w.toLong()*h <= 32_000_000 && maxOf(w,h) <= 8192) {
                    "Максимум 32 Мп и 8192 пикселя по стороне"
                }
                decoder.setTargetSampleSize((maxOf(w,h) / 128).coerceAtLeast(1))
            }.recycle()
            return file.path
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }
}

class Catalog(private val app: Volna) : SQLiteOpenHelper(app, "catalog.db", null, 1) {
    private val resolver = app.contentResolver
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE entries(id TEXT PRIMARY KEY, uri TEXT UNIQUE, category INTEGER,
            title TEXT, artist TEXT, duration INTEGER, description TEXT, cover TEXT, wallpaper TEXT, embedded TEXT)""")
        db.execSQL("""CREATE TABLE members(list TEXT REFERENCES entries(id) ON DELETE CASCADE,
            track TEXT REFERENCES entries(id) ON DELETE CASCADE, PRIMARY KEY(list,track))""")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private var visible = emptySet<String>()
    private var deviceIndex = emptyMap<String,String>()
    fun visibleDeviceKeys() = deviceIndex.filterValues { it in visible }.keys

    fun scan(): Int {
        val found = if (app.canReadAudio()) app.deviceSongs() else emptyList()
        val previous = read(all=true).entries
        val known = previous.mapTo(hashSetOf()) { it.id }
        val manual = previous.filterNot { it.automatic }.mapNotNullTo(hashSetOf()) {
            it.uri?.let { path -> documentKey(Uri.parse(path)) }
        }
        val hidden = app.prefs.getStringSet("hiddenMusic",emptySet()).orEmpty()
        val matches = found.filter { row -> row.entry.id !in hidden && row.keys.none { it in manual } }
        val db=writableDatabase
        db.beginTransaction()
        try {
            for(row in matches) if(row.entry.id !in known) save(row.entry)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        visible=matches.mapTo(hashSetOf()) { it.entry.id }
        deviceIndex=buildMap {
            for(row in found) for(key in row.keys) put(key,row.entry.id)
        }
        return matches.size
    }

    fun read(all: Boolean=false): Library {
        val entries = mutableListOf<Entry>()
        val links = mutableMapOf<String, MutableList<String>>()
        readableDatabase.rawQuery("SELECT * FROM entries ORDER BY rowid", null).use {
            while (it.moveToNext()) entries += Entry(it.getString(0), it.getString(1), it.getInt(2),
                it.getString(3), it.getString(4), it.getLong(5), it.getString(6),
                it.getString(7), it.getString(8), it.getString(9))
        }
        readableDatabase.rawQuery("SELECT list,track FROM members ORDER BY rowid", null).use {
            while (it.moveToNext()) links.getOrPut(it.getString(0)) { mutableListOf() }.add(it.getString(1))
        }
        if(all) return Library(entries,links)
        val shown = entries.filter { !it.automatic || it.id in visible }
        val ids = shown.mapTo(hashSetOf()) { it.id }
        return Library(shown,links.mapValues { (_,members) -> members.filter { it in ids } })
    }

    fun save(e: Entry) {
        val values = ContentValues().apply {
            put("id",e.id); put("uri",e.uri); put("category",e.category)
            put("title",e.title); put("artist",e.artist); put("duration",e.duration)
            put("description",e.description); put("cover",e.cover)
            put("wallpaper",e.wallpaper); put("embedded",e.embedded)
        }
        if (writableDatabase.update("entries", values, "id=?", arrayOf(e.id)) == 0)
            writableDatabase.insertOrThrow("entries", null, values)
    }

    fun remove(e: Entry) {
        val deviceId=if(e.automatic) e.id else e.uri?.let { deviceIndex[documentKey(Uri.parse(it))] }
        if(deviceId!=null) {
            val hidden=app.prefs.getStringSet("hiddenMusic",emptySet()).orEmpty()
            app.prefs.edit().putStringSet("hiddenMusic",hidden+deviceId).apply()
            visible=visible-deviceId
        }
        writableDatabase.delete("entries", "id=?", arrayOf(e.id))
        File(app.filesDir, "recognition/${e.id}").delete()
        listOfNotNull(e.embedded, e.wallpaper, e.cover).forEach { File(it).delete() }
        e.uri?.let { runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        app.prefs.edit().remove("pos_" + e.id).apply()
    }

    fun membership(list: String, track: String, add: Boolean) {
        if (add) writableDatabase.execSQL("INSERT OR IGNORE INTO members VALUES(?,?)", arrayOf(list,track))
        else writableDatabase.delete("members","list=? AND track=?", arrayOf(list,track))
    }

    fun keep(uri: Uri) = resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun audioIn(tree: Uri): List<Uri> {
        keep(tree)
        val found = mutableListOf<Uri>()
        val pending = ArrayDeque<String>()
        val visited = hashSetOf<String>()
        pending.add(DocumentsContract.getTreeDocumentId(tree))
        while (pending.isNotEmpty()) {
            val parent = pending.removeFirst()
            if (!visited.add(parent)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE,
                Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                while (it.moveToNext()) {
                    val id = it.getString(0)
                    val mime = it.getString(1).orEmpty()
                    if (mime == Document.MIME_TYPE_DIR) pending.add(id)
                    else if (mime.startsWith("audio/") || it.getString(2).orEmpty().substringAfterLast('.').lowercase()
                        in setOf("mp3","ogg","opus","wav","flac","m4a","m4b","aac"))
                        found += DocumentsContract.buildDocumentUriUsingTree(tree, id)
                }
            }
        }
        return found
    }

    fun import(uri: Uri, category: Int, individual: Boolean) {
        if (individual) keep(uri)
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null,null,null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Аудио"
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(app, uri)
            val title = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val cover = runCatching { meta.embeddedPicture?.let { app.picture(it.inputStream()) } }.getOrNull()
            save(Entry(uri = uri.toString(), category = category,
                title = title?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.'),
                artist = artist.orEmpty(), duration = duration?.toLongOrNull() ?: 0L, embedded = cover))
        } finally { meta.release() }
    }
}
