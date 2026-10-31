package com.alen.musicapp

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject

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

    fun search(context: Context, query: String): List<Song> {
        init(context)
        val request = YoutubeDLRequest("ytsearch20:$query").apply {
            addOption("--flat-playlist")
            addOption("-J")
        }
        return parseSearch(YoutubeDL.getInstance().execute(request).out)
    }
}

fun parseSearch(json: String): List<Song> {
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
