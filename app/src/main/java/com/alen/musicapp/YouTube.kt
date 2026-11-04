package com.alen.musicapp

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int?,
    val thumbnailUrl: String,
    /** The uploader's channel, which "Vai all'artista" opens; unknown for songs saved before it was kept. */
    val channelId: String? = null,
)

data class Artist(val channelId: String, val name: String)

class SearchResults(val artists: List<Artist>, val songs: List<Song>)

/** An album or single from a channel's Releases tab; YouTube serves both as a playlist. */
class Release(val title: String, val artist: String, val listId: String, val firstSongId: String, val songCount: Int)

object YouTube {
    private var ready = false

    // Blocking: call from a background thread. The first call unpacks Python (a few seconds).
    @Synchronized
    private fun init(context: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(context)
        // The yt-dlp bundled in the library goes stale as YouTube changes; a failed update keeps the bundled one.
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE) }
        ready = true
    }

    // Search and mixes go through the account when signed in, so they match what YouTube shows the user;
    // streaming and downloads stay anonymous to keep the account out of the bulk requests.
    private fun accountCookies(context: Context) = Account.cookieFile(context).takeIf { it.exists() }

    fun search(context: Context, query: String): SearchResults {
        val json = json(context, "ytsearch20:$query", accountCookies(context))
        return SearchResults(parseArtists(json), parseEntries(json))
    }

    // yt-dlp reads this tab but drops each release's song count, the only thing that tells a single
    // from an album (the "Album" label is on all of them); the page itself has it, and loads in ~0.5 s.
    // shortcut: only the first page of releases (~20-30, newest first); follow the continuation if an artist needs more.
    fun releases(channelId: String): List<Release> {
        val conn = URL("https://www.youtube.com/channel/$channelId/releases").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept-Language", "en")
        conn.setRequestProperty("Cookie", "SOCS=CAI") // skips the EU cookie-consent page
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        return parseReleases(conn.inputStream.use { it.readBytes().decodeToString() })
    }

    // A mix runs to ~300 songs and fetching them all takes ~20 s; the first 50 take ~5 s.
    // Mixes open from a seed song (watch?v=); "My Mix" comes back generic without the login cookies.
    fun mix(context: Context, ref: MixRef) = list(
        context,
        ref.seedId?.let { "https://www.youtube.com/watch?v=$it&list=${ref.listId}" }
            ?: "https://www.youtube.com/playlist?list=${ref.listId}",
        accountCookies(context),
        "-I", ":50",
    )

    // The signed-in home page; its mixes are "My Mix" and the ones YouTube picks for the account.
    fun homeMixes(context: Context): List<MixRef> {
        init(context)
        val request = YoutubeDLRequest(":ytrec").apply {
            addOption("--cookies", Account.cookieFile(context).absolutePath)
            addOption("--flat-playlist")
            addOption("-J")
            addOption("-I", ":60")
        }
        return parseHomeMixes(YoutubeDL.getInstance().execute(request).out)
    }

    // ExoPlayer reopens the stream on seeks and retries, so each song is looked up once (~3-5 s).
    // shortcut: YouTube's stream URLs expire after ~6 h, so a song paused that long fails to resume; add an expiry if that bites.
    private val streamUrls = ConcurrentHashMap<String, String>()

    fun streamUrl(context: Context, videoId: String): String = streamUrls.getOrPut(videoId) {
        init(context)
        val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId").apply {
            addOption("-f", "bestaudio[ext=m4a]/bestaudio")
            addOption("--no-playlist")
            addOption("-g")
        }
        YoutubeDL.getInstance().execute(request).out.trim().lines().first()
    }

    // Saves the audio as "<title> [<id>].<ext>" in dir; onProgress gets 0..1.
    fun download(context: Context, videoId: String, dir: File, onProgress: (Float) -> Unit) {
        init(context)
        val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId").apply {
            addOption("-f", "bestaudio[ext=m4a]/bestaudio")
            addOption("--no-playlist")
            addOption("--no-part") // the Music folder only accepts audio files, not .part
            addOption("--no-mtime")
            addOption("-o", File(dir, "%(title)s [%(id)s].%(ext)s").absolutePath)
        }
        YoutubeDL.getInstance().execute(request, null) { percent, _, _ -> onProgress(percent / 100f) }
    }

    private fun list(context: Context, url: String, cookies: File?, vararg options: String) =
        parseEntries(json(context, url, cookies, *options))

    private fun json(context: Context, url: String, cookies: File?, vararg options: String): String {
        init(context)
        val request = YoutubeDLRequest(url).apply {
            cookies?.let { addOption("--cookies", it.absolutePath) }
            addOption("--flat-playlist")
            addOption("--yes-playlist")
            addOption("-J")
            options.toList().chunked(2).forEach { (name, value) -> addOption(name, value) }
        }
        return YoutubeDL.getInstance().execute(request).out
    }
}

private fun entries(json: String): List<JSONObject> {
    val entries = JSONObject(json).optJSONArray("entries") ?: return emptyList()
    return (0 until entries.length()).map { entries.getJSONObject(it) }
}

// Searches also return channels and playlists ("YoutubeTab"); only videos are songs.
fun parseEntries(json: String): List<Song> = entries(json).filter { it.optString("ie_key") != "YoutubeTab" }.map { e ->
    val id = e.getString("id")
    Song(
        id = id,
        title = e.text("title"),
        artist = e.text("channel").ifEmpty { e.text("uploader") },
        durationSeconds = e.optDouble("duration").takeUnless { it.isNaN() }?.toInt(),
        thumbnailUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
        channelId = e.text("channel_id").ifEmpty { null },
    )
}

// Searching an artist's name puts their channel among the results.
fun parseArtists(json: String): List<Artist> = entries(json)
    .filter { it.optString("ie_key") == "YoutubeTab" && it.optString("id").startsWith("UC") }
    .map { Artist(it.getString("id"), it.text("title")) }

fun parseReleases(html: String): List<Release> {
    val start = html.indexOf("var ytInitialData = ")
    if (start < 0) error("Pagina dell'artista non riconosciuta")
    // The tokener reads one JSON value and stops, so the script after it doesn't matter.
    val data = JSONTokener(html.substring(start + "var ytInitialData = ".length)).nextValue()
    val found = mutableListOf<JSONObject>()
    fun walk(o: Any?) {
        when (o) {
            is JSONObject -> {
                val release = o.optJSONObject("playlistRenderer")
                if (release != null) found.add(release) else o.keys().forEach { walk(o.get(it)) }
            }
            is JSONArray -> for (i in 0 until o.length()) walk(o.get(i))
        }
    }
    walk(data)
    return found.mapNotNull { p ->
        val firstSong = p.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
        if (firstSong.isEmpty()) return@mapNotNull null
        // Runs are "Måneskin", " · ", "Album"; the artists are what comes before the dot.
        val runs = p.optJSONObject("shortBylineText")?.optJSONArray("runs")
        val byline = (0 until (runs?.length() ?: 0)).joinToString("") { runs!!.getJSONObject(it).text("text") }
        Release(
            title = p.optJSONObject("title")?.text("simpleText").orEmpty(),
            artist = byline.substringBeforeLast(" · "),
            listId = p.getString("playlistId"),
            firstSongId = firstSong,
            songCount = p.optString("videoCount").toIntOrNull() ?: 0,
        )
    }
}

data class MixRef(
    val title: String,
    val listId: String,
    val seedId: String?,
    val thumbnailUrl: String? = seedId?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
) {
    companion object {
        // A song's mix is the playlist RD + its id.
        fun of(song: Song) = MixRef("Mix di: ${song.title}", "RD${song.id}", song.id)
    }
}

fun parseHomeMixes(json: String): List<MixRef> {
    val entries = JSONObject(json).optJSONArray("entries") ?: return emptyList()
    return (0 until entries.length()).map { entries.getJSONObject(it) }
        .filter { it.optString("id").startsWith("RD") } // the rest of the home is videos and playlists
        .map { e ->
            val id = e.getString("id")
            // Video ids are 11 characters: RDMM<id> is "My Mix", RD<id> a song's mix.
            val seed = when {
                id.length == 15 && id.startsWith("RDMM") -> id.drop(4)
                id.length == 13 -> id.drop(2)
                else -> null
            }
            MixRef(
                title = if (id.startsWith("RDMM")) "Il mio mix" else e.text("title"),
                listId = id,
                seedId = seed,
                thumbnailUrl = seed?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" }
                    ?: e.optJSONArray("thumbnails")?.optJSONObject(0)?.optString("url"),
            )
        }
        .sortedByDescending { it.listId.startsWith("RDMM") }
}

// How songs are saved in the app's JSON files (downloads, history, playlists).
fun Song.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("artist", artist)
    .put("duration", durationSeconds ?: JSONObject.NULL)
    .put("thumbnail", thumbnailUrl)
    .put("channel", channelId) // null leaves the key out

fun JSONObject.toSong() = Song(
    id = getString("id"),
    title = getString("title"),
    artist = getString("artist"),
    durationSeconds = if (isNull("duration")) null else getInt("duration"),
    thumbnailUrl = getString("thumbnail"),
    channelId = text("channel").ifEmpty { null },
)

fun List<Song>.toJsonArray() = JSONArray(map { it.toJson() })

fun JSONArray.toSongs() = (0 until length()).map { getJSONObject(it).toSong() }

// Android's optString turns a JSON null into the text "null".
private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

fun formatDuration(seconds: Int?) = seconds?.let { "%d:%02d".format(it / 60, it % 60) } ?: ""
