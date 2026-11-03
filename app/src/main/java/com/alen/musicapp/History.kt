package com.alen.musicapp

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import java.io.File

// Recently played songs, newest first. Written by PlaybackService, which is alive whenever music plays,
// so songs heard with the screen off or the app closed are recorded too.
object History {
    private const val MAX = 50

    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "history.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = file(context)
        if (file.exists()) _songs.value = JSONArray(file.readText()).toSongs()
    }

    @Synchronized
    fun record(context: Context, song: Song) {
        load(context)
        // A song heard again moves to the top instead of appearing twice.
        _songs.update { (listOf(song) + it.filter { s -> s.id != song.id }).take(MAX) }
        file(context).writeText(_songs.value.toJsonArray().toString())
    }
}
