package com.alen.musicapp

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One song's listening record: real listens, skips, and when it was last heard (ms since 1970, 0 = unknown). */
data class SongStats(val song: Song, val plays: Int, val skips: Int, val lastPlayed: Long)

/**
 * How many times each song was really listened to or skipped: what the Daily Mixes and Scopri learn the taste from.
 * Written by PlaybackService, like History, so songs heard with the screen off count too.
 */
object PlayStats {
    /** A song heard this long counts as listened to; dropped before, by going to the next one, as skipped. */
    const val LISTENED_MS = 30_000L

    private val _all = MutableStateFlow<Map<String, SongStats>>(emptyMap())
    val all: StateFlow<Map<String, SongStats>> = _all.asStateFlow()

    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "play_stats.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = file(context)
        if (file.exists()) {
            val array = JSONArray(file.readText())
            _all.value = (0 until array.length()).map { array.getJSONObject(it) }.associate { o ->
                val song = o.getJSONObject("song").toSong()
                song.id to SongStats(song, o.getInt("plays"), o.getInt("skips"), o.getLong("last"))
            }
        } else {
            // The first time: the songs already in the history count as one listen each, so the mixes have something to start from.
            History.load(context)
            _all.value = History.songs.value.associate { it.id to SongStats(it, 1, 0, 0) }
            save(context)
        }
    }

    fun played(context: Context, song: Song) = change(context, song) { it.copy(plays = it.plays + 1, lastPlayed = System.currentTimeMillis()) }

    fun skipped(context: Context, song: Song) = change(context, song) { it.copy(skips = it.skips + 1) }

    @Synchronized
    private fun change(context: Context, song: Song, edit: (SongStats) -> SongStats) {
        load(context)
        val old = _all.value[song.id] ?: SongStats(song, 0, 0, 0)
        _all.value = _all.value + (song.id to edit(old).copy(song = song)) // the newest title and cover
        save(context)
    }

    private fun save(context: Context) {
        val array = JSONArray(_all.value.values.map {
            JSONObject().put("song", it.song.toJson()).put("plays", it.plays).put("skips", it.skips).put("last", it.lastPlayed)
        })
        file(context).writeText(array.toString())
    }
}
