package dev.losku.volna

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class SpotifyTrackInfo(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationMs: Long = 0L,
    val spotifyUrl: String
)

data class SpotifyImportResult(
    val playlistTitle: String?,
    val tracksImported: Int,
    val errors: List<String> = emptyList()
)

object SpotifyImporter {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val COBALT_INSTANCES = listOf(
        "https://api.cobalt.tools",
        "https://cobalt.kavin.rocks",
        "https://api.cobalt.best"
    )

    private val PIPED_INSTANCES = listOf(
        "https://pipedapi.kavin.rocks",
        "https://api.piped.projectsegfau.lt",
        "https://pipedapi.drgns.space"
    )

    suspend fun importUrl(
        app: Volna,
        inputUrl: String,
        category: Int = 0,
        onProgress: (current: Int, total: Int, name: String) -> Unit = { _, _, _ -> }
    ): SpotifyImportResult = withContext(Dispatchers.IO) {
        val cleanUrl = resolveCleanUrl(inputUrl.trim())
        require(cleanUrl.contains("spotify.com") || cleanUrl.contains("spotify.link")) {
            "Ссылка должна вести на spotify.com"
        }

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

        require(tracksToDownload.isNotEmpty()) {
            "Не удалось извлечь информацию о треках по данной ссылке."
        }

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
            val displayName = if (track.artist.isNotBlank()) "${track.artist} - ${track.title}" else track.title
            onProgress(index + 1, tracksToDownload.size, displayName)
            try {
                val downloadedEntry = downloadTrackWithCobaltOrFallback(app, track, category)
                if (downloadedEntry != null) {
                    successCount++
                    playlistEntry?.let { p ->
                        app.db.membership(p.id, downloadedEntry.id, true)
                    }
                } else {
                    errors.add("Не удалось скачать: $displayName")
                }
            } catch (e: Exception) {
                errors.add("Ошибка при скачивании $displayName: ${e.message}")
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
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                client.newCall(req).execute().use { resp ->
                    url = resp.request.url.toString()
                }
            }
        }
        return url
    }

    private fun fetchTrackInfo(url: String): SpotifyTrackInfo? {
        val clean = url.substringBefore("?")
        val odesliInfo = fetchOdesliTrackInfo(clean)
        if (odesliInfo != null) return odesliInfo

        val oembedUrl = "https://open.spotify.com/oembed?url=" + URLEncoder.encode(clean, "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url(oembedUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val fullTitle = json.optString("title", "")
                    val artistName = json.optString("author_name", "")
                    val artworkUrl = if (json.has("thumbnail_url")) json.optString("thumbnail_url") else null

                    val (artist, title) = parseArtistAndTitle(fullTitle, artistName)
                    SpotifyTrackInfo(
                        title = title,
                        artist = artist,
                        artworkUrl = artworkUrl,
                        spotifyUrl = clean
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun fetchOdesliTrackInfo(spotifyUrl: String): SpotifyTrackInfo? {
        val odesliUrl = "https://api.song.link/v1-alpha.1/links?url=" + URLEncoder.encode(spotifyUrl, "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url(odesliUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())

                val entityId = json.optString("entityUniqueId", "")
                val entities = json.optJSONObject("entitiesByUniqueId")
                val entity = if (entityId.isNotBlank() && entities != null) entities.optJSONObject(entityId) else null

                val title = entity?.optString("title", "") ?: ""
                val artist = entity?.optString("artistName", "") ?: ""
                val artUrl = if (entity?.has("thumbnailUrl") == true) entity.optString("thumbnailUrl") else null

                if (title.isNotBlank()) {
                    SpotifyTrackInfo(
                        title = title,
                        artist = artist,
                        artworkUrl = artUrl,
                        spotifyUrl = spotifyUrl
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun fetchPlaylistOrAlbum(url: String): Pair<String?, List<SpotifyTrackInfo>> {
        var titleName: String? = null
        var mainArt: String? = null

        val cleanUrl = url.substringBefore("?")
        val oembedUrl = "https://open.spotify.com/oembed?url=" + URLEncoder.encode(cleanUrl, "UTF-8")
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
            cleanUrl.contains("/playlist/") -> "https://open.spotify.com/embed/playlist/" + cleanUrl.substringAfter("/playlist/").substringBefore("/")
            cleanUrl.contains("/album/") -> "https://open.spotify.com/embed/album/" + cleanUrl.substringAfter("/album/").substringBefore("/")
            else -> cleanUrl
        }

        val tracks = mutableListOf<SpotifyTrackInfo>()
        val trackIds = mutableListOf<String>()

        runCatching {
            val req = Request.Builder()
                .url(embedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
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
                                    val uriStr = item.optString("uri", "")
                                    val id = if (uriStr.contains("track:")) uriStr.substringAfter("track:") else null
                                    val tUrl = if (id != null) "https://open.spotify.com/track/$id" else cleanUrl
                                    if (trackTitle.isNotBlank()) {
                                        tracks.add(SpotifyTrackInfo(trackTitle, trackArtist, art, duration, tUrl))
                                    }
                                }
                            }
                        }
                    }

                    if (tracks.isEmpty()) {
                        val pattern = Pattern.compile("spotify:track:([a-zA-Z0-9]+)")
                        val matcher = pattern.matcher(html)
                        val seen = hashSetOf<String>()
                        while (matcher.find()) {
                            val id = matcher.group(1)
                            if (id != null && seen.add(id)) {
                                trackIds.add(id)
                            }
                        }
                    }
                }
            }
        }

        if (tracks.isEmpty() && trackIds.isNotEmpty()) {
            trackIds.take(100).forEach { id ->
                val track = fetchTrackInfo("https://open.spotify.com/track/$id")
                if (track != null) tracks.add(track)
            }
        }

        if (tracks.isEmpty()) {
            val single = fetchTrackInfo(cleanUrl)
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

    private fun downloadTrackWithCobaltOrFallback(app: Volna, track: SpotifyTrackInfo, category: Int): Entry? {
        val audioDownloadUrl = getDownloadUrlFromCobalt(track.spotifyUrl)
            ?: searchAudioUrlViaPiped(if (track.artist.isNotBlank()) "${track.artist} ${track.title}" else track.title)
            ?: return null

        val audioFile = File(app.filesDir, "spotify_${UUID.randomUUID()}.mp3")
        val req = Request.Builder()
            .url(audioDownloadUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.byteStream()?.use { input ->
                FileOutputStream(audioFile).use { output ->
                    input.copyTo(output)
                }
            }
        }

        if (audioFile.length() < 30 * 1024) {
            audioFile.delete()
            return null
        }

        var coverPath: String? = null
        if (!track.artworkUrl.isNullOrBlank()) {
            runCatching {
                val artReq = Request.Builder().url(track.artworkUrl).header("User-Agent", "Mozilla/5.0").build()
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

    private fun getDownloadUrlFromCobalt(spotifyUrl: String): String? {
        for (instance in COBALT_INSTANCES) {
            val url = runCatching {
                val jsonBody = JSONObject().apply {
                    put("url", spotifyUrl)
                    put("downloadMode", "audio")
                    put("audioFormat", "mp3")
                }
                val body = jsonBody.toString().toRequestBody("application/json".toMediaType())
                val req = Request.Builder()
                    .url("$instance/api/json")
                    .post(body)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Mozilla/5.0")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val respJson = JSONObject(resp.body?.string().orEmpty())
                        val status = respJson.optString("status", "")
                        if (status == "redirect" || status == "stream" || status == "picker") {
                            val direct = respJson.optString("url", "")
                            if (direct.isNotBlank()) direct else respJson.optJSONArray("picker")?.optJSONObject(0)?.optString("url")
                        } else null
                    } else null
                }
            }.getOrNull()

            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private fun searchAudioUrlViaPiped(query: String): String? {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        for (base in PIPED_INSTANCES) {
            val streamUrl = runCatching {
                val searchUrl = "$base/search?q=$encodedQuery&filter=music_songs"
                val req = Request.Builder().url(searchUrl).header("User-Agent", "Mozilla/5.0").build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val items = json.optJSONArray("items") ?: JSONArray()
                        if (items.length() > 0) {
                            val first = items.getJSONObject(0)
                            val urlPath = first.optString("url", "")
                            val videoId = if (urlPath.contains("v=")) urlPath.substringAfter("v=") else urlPath.substringAfterLast("/")
                            if (videoId.isNotBlank()) {
                                val sReq = Request.Builder().url("$base/streams/$videoId").build()
                                client.newCall(sReq).execute().use { sResp ->
                                    if (sResp.isSuccessful) {
                                        val sJson = JSONObject(sResp.body?.string().orEmpty())
                                        val audioStreams = sJson.optJSONArray("audioStreams") ?: JSONArray()
                                        selectBestAudioStream(audioStreams)
                                    } else null
                                }
                            } else null
                        } else null
                    } else null
                }
            }.getOrNull()

            if (!streamUrl.isNullOrBlank()) return streamUrl
        }
        return null
    }

    private fun selectBestAudioStream(streams: JSONArray): String? {
        var bestUrl: String? = null
        var maxBitrate = -1
        for (i in 0 until streams.length()) {
            val stream = streams.getJSONObject(i)
            val bitrate = stream.optInt("bitrate", 0)
            val url = stream.optString("url", "")
            if (url.isNotBlank() && bitrate > maxBitrate) {
                maxBitrate = bitrate
                bestUrl = url
            }
        }
        return bestUrl
    }
}
