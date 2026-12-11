package com.alen.musicapp

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * A playlist made in the app. Normal ones live in the Library and download every song added, so they
 * play offline; virtual ones live in Search and stream. That is the only difference, hence one flag.
 */
data class Playlist(val id: String, val name: String, val virtual: Boolean, val songs: List<Song>)

object Playlists {
    private val _all = MutableStateFlow<List<Playlist>>(emptyList())
    val all: StateFlow<List<Playlist>> = _all.asStateFlow()

    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "playlists.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = file(context)
        if (!file.exists()) return
        val array = JSONArray(file.readText())
        // Older files also have the VHS "label" each playlist had; it is no longer used.
        _all.value = (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Playlist(o.getString("id"), o.getString("name"), o.getBoolean("virtual"), o.getJSONArray("songs").toSongs())
        }
    }

    @Synchronized
    fun create(context: Context, name: String, virtual: Boolean): Playlist {
        val playlist = Playlist(UUID.randomUUID().toString(), name.trim(), virtual, emptyList())
        change(context) { it + playlist }
        return playlist
    }

    /** Makes a playlist with a fixed id (e.g. the liked songs) if it isn't there yet; it goes first in the list. */
    @Synchronized
    fun ensure(context: Context, id: String, name: String) {
        load(context)
        if (_all.value.none { it.id == id }) change(context) { listOf(Playlist(id, name, virtual = true, songs = emptyList())) + it }
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String) = change(context) { list ->
        list.map { if (it.id == id) it.copy(name = name.trim()) else it }
    }

    @Synchronized
    fun delete(context: Context, id: String) = change(context) { list -> list.filter { it.id != id } }

    /** Adds the songs not already in it; a normal playlist also downloads them. */
    @Synchronized
    fun add(context: Context, id: String, songs: List<Song>) {
        val playlist = _all.value.firstOrNull { it.id == id } ?: return
        val new = songs.distinctBy { it.id }.filter { s -> playlist.songs.none { it.id == s.id } }
        if (new.isEmpty()) return
        change(context) { list -> list.map { if (it.id == id) it.copy(songs = it.songs + new) else it } }
        if (!playlist.virtual) Downloads.enqueue(context, new)
    }

    @Synchronized
    fun remove(context: Context, id: String, songId: String) = change(context) { list ->
        list.map { if (it.id == id) it.copy(songs = it.songs.filter { s -> s.id != songId }) else it }
    }

    // Every change makes a new list (so screens watching `all` redraw) and saves it.
    private fun change(context: Context, edit: (List<Playlist>) -> List<Playlist>) {
        load(context)
        _all.value = edit(_all.value)
        val array = JSONArray(_all.value.map {
            JSONObject().put("id", it.id).put("name", it.name).put("virtual", it.virtual).put("songs", it.songs.toJsonArray())
        })
        file(context).writeText(array.toString())
    }
}
