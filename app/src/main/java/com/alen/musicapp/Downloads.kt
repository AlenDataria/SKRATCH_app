package com.alen.musicapp

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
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
        // Drops songs whose file was deleted from outside the app.
        _songs.value = JSONArray(file.readText()).toSongs().filter { fileFor(it.id) != null }
    }

    /** Once the audio permission is granted, songs hidden because their files weren't visible come back. */
    @Synchronized
    fun reload(context: Context) {
        loaded = false
        load(context)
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

    /** Songs whose files only Android may delete, with the dialog asking the user; MainActivity shows it. */
    class DeleteRequest(val songs: List<Song>, val sender: IntentSender)

    private val _deleteRequest = MutableStateFlow<DeleteRequest?>(null)
    val deleteRequest: StateFlow<DeleteRequest?> = _deleteRequest.asStateFlow()

    @Synchronized
    fun delete(context: Context, songs: List<Song>) {
        val blocked = mutableListOf<Pair<Song, Uri>>()
        for (song in songs) {
            val file = fileFor(song.id)
            // Files from before a reinstall belong to the old install: the app can read them but not delete them,
            // so they go to Android, which deletes them once the user says yes.
            if (file != null && !file.delete()) {
                val uri = mediaUri(context, file)
                if (uri != null && Build.VERSION.SDK_INT >= 30) blocked += song to uri
                else _error.value = "${song.title}: non posso eliminarlo, cancellalo dall'app File (Musica/Music_app)"
                continue
            }
            // Scanning a path that no longer exists drops it from MediaStore, so other players forget it too.
            file?.let { MediaScannerConnection.scanFile(context, arrayOf(it.path), null, null) }
            forget(context, song)
        }
        if (blocked.isNotEmpty() && Build.VERSION.SDK_INT >= 30) {
            val sender = MediaStore.createDeleteRequest(context.contentResolver, blocked.map { it.second }).intentSender
            _deleteRequest.value = DeleteRequest(blocked.map { it.first }, sender)
        }
    }

    /** Android's dialog was answered; on yes it has already deleted the files. */
    @Synchronized
    fun deleteAnswered(context: Context, deleted: Boolean) {
        val request = _deleteRequest.value ?: return
        _deleteRequest.value = null
        if (deleted) request.songs.forEach { forget(context, it) }
    }

    private fun forget(context: Context, song: Song) {
        _songs.update { list -> list.filter { it.id != song.id } }
        save(context)
    }

    /** Opens Android's share panel (WhatsApp, mail…) with the songs' audio files. */
    fun share(context: Context, songs: List<Song>) {
        val uris = songs.mapNotNull { s -> fileFor(s.id)?.let { mediaUri(context, it) } }
        if (uris.isEmpty()) {
            Toast.makeText(context, "File non trovato sul telefono", Toast.LENGTH_SHORT).show()
            return
        }
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType("audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun mediaUri(context: Context, file: File): Uri? = context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Audio.Media._ID),
        "${MediaStore.Audio.Media.DATA} = ?",
        arrayOf(file.absolutePath),
        null,
    )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }

    private fun save(context: Context) {
        indexFile(context).writeText(_songs.value.toJsonArray().toString())
    }
}
