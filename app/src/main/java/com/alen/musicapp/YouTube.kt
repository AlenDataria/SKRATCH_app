package com.alen.musicapp

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int?,
    val thumbnailUrl: String,
)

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

    fun search(context: Context, query: String) = list(context, "ytsearch20:$query")

    // A song's mix is the playlist RD + its id; no login needed.
    // A mix runs to ~300 songs and fetching them all takes ~20 s; the first 50 take ~5 s.
    fun mix(context: Context, videoId: String) =
        list(context, "https://www.youtube.com/watch?v=$videoId&list=RD$videoId", "-I", ":50")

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

    private fun list(context: Context, url: String, vararg options: String): List<Song> {
        init(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("--yes-playlist")
            addOption("-J")
            options.toList().chunked(2).forEach { (name, value) -> addOption(name, value) }
        }
        return parseEntries(YoutubeDL.getInstance().execute(request).out)
    }
}

fun parseEntries(json: String): List<Song> {
    val entries = JSONObject(json).optJSONArray("entries") ?: return emptyList()
    return (0 until entries.length()).map { i ->
        val e = entries.getJSONObject(i)
        val id = e.getString("id")
        Song(
            id = id,
            title = e.text("title"),
            artist = e.text("channel").ifEmpty { e.text("uploader") },
            durationSeconds = e.optDouble("duration").takeUnless { it.isNaN() }?.toInt(),
            thumbnailUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
        )
    }
}

// Android's optString turns a JSON null into the text "null".
private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

fun formatDuration(seconds: Int?) = seconds?.let { "%d:%02d".format(it / 60, it % 60) } ?: ""
