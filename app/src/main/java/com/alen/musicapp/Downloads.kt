package com.alen.musicapp

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Downloads {
    // Public Music folder, so other players see the files.
    // shortcut: writing here by path needs Android 11+; older phones would need the storage permission.
    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Music_app")

    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    /** Downloaded songs, newest first. */
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** Queued or downloading songs by id, 0..1. */
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val queue = ArrayDeque<Song>()
    private var running = false
    private var loaded = false

    private fun indexFile(context: Context) = File(context.filesDir, "downloads.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = indexFile(context)
        if (!file.exists()) return
        val array = JSONArray(file.readText())
        // Drops songs whose file was deleted from outside the app.
        _songs.value = (0 until array.length()).map { array.getJSONObject(it).toSong() }.filter { fileFor(it.id) != null }
    }

    fun fileFor(videoId: String): File? = dir.listFiles()?.firstOrNull { it.name.contains("[$videoId].") }

    @Synchronized
    fun enqueue(context: Context, songs: List<Song>) {
        load(context)
        val new = songs.distinctBy { it.id }
            .filter { s -> s.id !in _progress.value && _songs.value.none { it.id == s.id } }
        if (new.isEmpty()) return
        queue.addAll(new)
        _progress.update { it + new.associate { s -> s.id to 0f } }
        _error.value = null
        if (!running) {
            running = true
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }

    @Synchronized
    fun next(): Song? = queue.removeFirstOrNull().also { if (it == null) running = false }

    // Blocking: runs on the download service's thread.
    fun download(context: Context, song: Song, onProgress: (Float) -> Unit) {
        try {
            dir.mkdirs()
            YouTube.download(context, song.id, dir) { p ->
                _progress.update { it + (song.id to p) }
                onProgress(p)
            }
            val file = fileFor(song.id) ?: throw IllegalStateException("file non trovato dopo il download")
            MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
            synchronized(this) {
                _songs.update { listOf(song) + it }
                save(context)
            }
        } catch (e: Exception) {
            _error.value = "${song.title}: ${(e.message ?: e.toString()).take(200)}"
        } finally {
            _progress.update { it - song.id }
        }
    }

    private fun save(context: Context) {
        indexFile(context).writeText(JSONArray(_songs.value.map { it.toJson() }).toString())
    }
}

private fun Song.toJson() = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("artist", artist)
    .put("duration", durationSeconds ?: JSONObject.NULL)
    .put("thumbnail", thumbnailUrl)

private fun JSONObject.toSong() = Song(
    id = getString("id"),
    title = getString("title"),
    artist = getString("artist"),
    durationSeconds = if (isNull("duration")) null else getInt("duration"),
    thumbnailUrl = getString("thumbnail"),
)
