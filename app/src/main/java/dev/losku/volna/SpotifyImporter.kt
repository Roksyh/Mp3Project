package dev.losku.volna

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

data class SpotifyTrackInfo(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationMs: Long = 0L
)

data class SpotifyImportResult(
    val playlistTitle: String?,
    val tracksImported: Int,
    val errors: List<String> = emptyList()
)

object SpotifyImporter {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun importUrl(
        app: Volna,
        inputUrl: String,
        category: Int = 0,
        onProgress: (current: Int, total: Int, name: String) -> Unit = { _, _, _ -> }
    ): SpotifyImportResult = withContext(Dispatchers.IO) {
        val cleanUrl = resolveCleanUrl(inputUrl.trim())
        require(cleanUrl.contains("spotify.com")) { "Ссылка должна вести на spotify.com" }

        val tracksToDownload = mutableListOf<SpotifyTrackInfo>()
        var playlistName: String? = null

        when {
            cleanUrl.contains("/track/") -> {
                val track = fetchTrackInfo(cleanUrl)
                if (track != null) tracksToDownload.add(track)
            }
            cleanUrl.contains("/playlist/") || cleanUrl.contains("/album/") -> {
                val (title, tracks) = fetchPlaylistOrAlbum(cleanUrl)
                playlistName = title
                tracksToDownload.addAll(tracks)
            }
            else -> {
                val track = fetchTrackInfo(cleanUrl)
                if (track != null) tracksToDownload.add(track)
            }
        }

        require(tracksToDownload.isNotEmpty()) { "Не удалось извлечь треки по данной ссылке" }

        var playlistEntry: Entry? = null
        if (playlistName != null || tracksToDownload.size > 1) {
            val pName = playlistName ?: "Плейлист Spotify"
            val pEntry = Entry(
                id = UUID.randomUUID().toString(),
                category = 1,
                title = pName,
                description = "Импортировано из Spotify"
            )
            app.db.save(pEntry)
            playlistEntry = pEntry
        }

        val errors = mutableListOf<String>()
        var successCount = 0

        tracksToDownload.forEachIndexed { index, track ->
            onProgress(index + 1, tracksToDownload.size, "${track.artist} - ${track.title}")
            try {
                val downloadedEntry = downloadTrack(app, track, category)
                if (downloadedEntry != null) {
                    successCount++
                    playlistEntry?.let { p ->
                        app.db.membership(p.id, downloadedEntry.id, true)
                    }
                } else {
                    errors.add("Не удалось найти или скачать: ${track.artist} - ${track.title}")
                }
            } catch (e: Exception) {
                errors.add("Ошибка при скачивании ${track.title}: ${e.message}")
            }
        }

        SpotifyImportResult(
            playlistTitle = playlistEntry?.title,
            tracksImported = successCount,
            errors = errors
        )
    }

    private fun resolveCleanUrl(rawUrl: String): String {
        var url = rawUrl
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        if (url.contains("spotify.link")) {
            try {
                val req = Request.Builder().url(url).head().build()
                client.newCall(req).execute().use { resp ->
                    url = resp.request.url.toString()
                }
            } catch (_: Exception) {}
        }
        return url
    }

    private fun fetchTrackInfo(url: String): SpotifyTrackInfo? {
        val oembedUrl = "https://open.spotify.com/oembed?url=" + URLEncoder.encode(url, "UTF-8")
        val req = Request.Builder()
            .url(oembedUrl)
            .header("User-Agent", "Mozilla/5.0 (Android; VolnaApp)")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val json = JSONObject(body)
            val fullTitle = json.optString("title", "")
            val artistName = json.optString("author_name", "")
            val artworkUrl = if (json.has("thumbnail_url")) json.optString("thumbnail_url") else null

            val (artist, title) = parseArtistAndTitle(fullTitle, artistName)
            return SpotifyTrackInfo(
                title = title,
                artist = artist,
                artworkUrl = artworkUrl
            )
        }
    }

    private fun fetchPlaylistOrAlbum(url: String): Pair<String?, List<SpotifyTrackInfo>> {
        val oembedUrl = "https://open.spotify.com/oembed?url=" + URLEncoder.encode(url, "UTF-8")
        var titleName: String? = null
        var mainArt: String? = null

        runCatching {
            val req = Request.Builder().url(oembedUrl).build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    if (json.has("title")) titleName = json.optString("title")
                    if (json.has("thumbnail_url")) mainArt = json.optString("thumbnail_url")
                }
            }
        }

        val embedUrl = when {
            url.contains("/playlist/") -> "https://open.spotify.com/embed/playlist/" + url.substringAfter("/playlist/").substringBefore("?").substringBefore("/")
            url.contains("/album/") -> "https://open.spotify.com/embed/album/" + url.substringAfter("/album/").substringBefore("?").substringBefore("/")
            else -> url
        }

        val tracks = mutableListOf<SpotifyTrackInfo>()
        runCatching {
            val req = Request.Builder()
                .url(embedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    val scriptTag = "<script id=\"__NEXT_DATA__\" type=\"application/json\">"
                    if (html.contains(scriptTag)) {
                        val jsonStr = html.substringAfter(scriptTag).substringBefore("</script>")
                        val root = JSONObject(jsonStr)
                        val entity = root.optJSONObject("props")
                            ?.optJSONObject("pageProps")
                            ?.optJSONObject("state")
                            ?.optJSONObject("data")
                            ?.optJSONObject("entity")

                        if (entity != null) {
                            if (titleName == null && entity.has("name")) titleName = entity.optString("name")
                            val trackList = entity.optJSONObject("trackList")?.optJSONArray("items")
                                ?: entity.optJSONArray("trackList")
                                ?: entity.optJSONObject("tracks")?.optJSONArray("items")

                            if (trackList != null) {
                                for (i in 0 until trackList.length()) {
                                    val item = trackList.optJSONObject(i) ?: continue
                                    val trackTitle = item.optString("title", item.optString("name", ""))
                                    val trackArtist = item.optString("subtitle", item.optString("artists", ""))
                                    val duration = item.optLong("duration", 0L)
                                    val art = if (item.has("thumbnail")) item.optString("thumbnail") else mainArt
                                    if (trackTitle.isNotBlank()) {
                                        tracks.add(SpotifyTrackInfo(trackTitle, trackArtist, art, duration))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (tracks.isEmpty() && titleName != null) {
            val single = fetchTrackInfo(url)
            if (single != null) tracks.add(single)
        }

        return Pair(titleName, tracks)
    }

    private fun parseArtistAndTitle(fullTitle: String, fallbackArtist: String): Pair<String, String> {
        return when {
            fullTitle.contains(" - ") -> {
                val parts = fullTitle.split(" - ", limit = 2)
                Pair(parts[0].trim(), parts[1].trim())
            }
            fullTitle.contains(" by ") -> {
                val parts = fullTitle.split(" by ", limit = 2)
                Pair(parts[1].trim(), parts[0].trim())
            }
            fallbackArtist.isNotBlank() -> Pair(fallbackArtist.trim(), fullTitle.trim())
            else -> Pair("Неизвестный исполнитель", fullTitle.trim())
        }
    }

    private fun downloadTrack(app: Volna, track: SpotifyTrackInfo, category: Int): Entry? {
        val query = "${track.artist} ${track.title}".trim()
        val audioUrl = findAudioStreamUrl(query) ?: return null

        val audioFile = File(app.filesDir, "spotify_${UUID.randomUUID()}.mp3")
        val req = Request.Builder().url(audioUrl).header("User-Agent", "Mozilla/5.0").build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.byteStream()?.use { input ->
                FileOutputStream(audioFile).use { output ->
                    input.copyTo(output)
                }
            }
        }

        var coverPath: String? = null
        if (!track.artworkUrl.isNullOrBlank()) {
            runCatching {
                val artReq = Request.Builder().url(track.artworkUrl).build()
                client.newCall(artReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.byteStream()?.let { stream ->
                            coverPath = app.picture(stream)
                        }
                    }
                }
            }
        }

        val entry = Entry(
            id = UUID.randomUUID().toString(),
            uri = Uri.fromFile(audioFile).toString(),
            category = category,
            title = track.title,
            artist = track.artist,
            duration = track.durationMs,
            embedded = coverPath
        )
        app.db.save(entry)
        return entry
    }

    private fun findAudioStreamUrl(query: String): String? {
        val instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://api.piped.private.coffee",
            "https://pipedapi.mha.fi"
        )
        val encodedQuery = URLEncoder.encode(query, "UTF-8")

        for (base in instances) {
            runCatching {
                val searchUrl = "$base/search?q=$encodedQuery&filter=music_songs"
                val req = Request.Builder().url(searchUrl).header("User-Agent", "Mozilla/5.0").build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val json = JSONObject(body)
                        val items = json.optJSONArray("items") ?: JSONArray()
                        if (items.length() > 0) {
                            val first = items.getJSONObject(0)
                            val urlPath = first.optString("url", "")
                            val videoId = if (urlPath.contains("v=")) urlPath.substringAfter("v=") else urlPath.substringAfterLast("/")
                            if (videoId.isNotBlank()) {
                                val streamUrl = "$base/streams/$videoId"
                                val sReq = Request.Builder().url(streamUrl).build()
                                client.newCall(sReq).execute().use { sResp ->
                                    if (sResp.isSuccessful) {
                                        val sJson = JSONObject(sResp.body?.string().orEmpty())
                                        val audioStreams = sJson.optJSONArray("audioStreams") ?: JSONArray()
                                        if (audioStreams.length() > 0) {
                                            var bestUrl: String? = null
                                            var maxBitrate = -1
                                            for (i in 0 until audioStreams.length()) {
                                                val stream = audioStreams.getJSONObject(i)
                                                val bitrate = stream.optInt("bitrate", 0)
                                                val sUrl = stream.optString("url", "")
                                                if (sUrl.isNotBlank() && bitrate > maxBitrate) {
                                                    maxBitrate = bitrate
                                                    bestUrl = sUrl
                                                }
                                            }
                                            if (bestUrl != null) return bestUrl
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return null
    }
}
