package com.alen.musicapp

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A Daily Mix: its songs ride in the MixRef; `artists` is the line under the cover. */
class DailyMix(val ref: MixRef, val artists: String)

/**
 * Spotify-like Daily Mixes, remade once a day: the most-listened artists, grouped so that artists
 * YouTube Music calls similar share a mix, each mix alternating the user's favourite songs of those
 * artists with their radios (which bring songs not heard yet).
 */
object DailyMixes {
    private const val TOP_ARTISTS = 8
    private const val SONGS = 50
    private const val MIN_SONGS = 15

    private val _mixes = MutableStateFlow<List<DailyMix>>(emptyList())
    val mixes: StateFlow<List<DailyMix>> = _mixes.asStateFlow()

    private var refreshing = false

    private fun file(context: Context) = File(context.filesDir, "daily_mixes.json")

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    /** Shows today's mixes, making them first if the saved ones are from another day (needs the network, ~5-10 s). */
    fun refresh(context: Context, scope: CoroutineScope) {
        if (refreshing) return
        refreshing = true
        scope.launch(Dispatchers.IO) {
            try {
                val saved = runCatching { JSONObject(file(context).readText()) }.getOrNull()
                // Yesterday's are better than nothing while today's are made; a broken file is just remade.
                saved?.let { runCatching { load(it) }.getOrNull() }?.let { _mixes.value = it }
                if (saved?.optString("day") != today()) {
                    val made = build(context)
                    if (made.isNotEmpty()) {
                        _mixes.value = made
                        file(context).writeText(save(made).toString())
                    }
                }
            } catch (e: Exception) {
                // No network or YouTube changed: keep what is shown, try again at the next start.
            } finally {
                refreshing = false
            }
        }
    }

    private suspend fun build(context: Context): List<DailyMix> = coroutineScope {
        PlayStats.load(context)
        val stats = PlayStats.all.value.values.filter { it.song.channelId != null }
        // An artist's score: listens, minus half the skips.
        val top = stats.groupBy { it.song.channelId!! }
            .mapValues { (_, songs) -> songs.sumOf { it.plays } - songs.sumOf { it.skips } / 2.0 }
            .entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(TOP_ARTISTS).map { it.key }
        val pages = top.map { id -> async { runCatching { YouTubeMusic.artist(context, id) }.getOrNull() } }.awaitAll()
        // Compared by name: a song knows its uploader's channel, which is often not the id of the YouTube Music
        // artist page that "similar artists" link to, while the names match.
        val byName = top.indices.filter { pages[it] != null }.associateBy { pages[it]!!.name.lowercase() }
        val similar = byName.mapValues { (_, i) -> pages[i]!!.shelves.flatMap { it.items }.mapNotNull { it.artist?.name?.lowercase() }.toSet() }
        groupArtists(byName.keys.toList(), similar).mapIndexed { n, names ->
            val group = names.map { byName.getValue(it) }
            val groupPages = group.map { pages[it]!! }
            val channels = group.map { top[it] }
            val favourites = stats.filter { it.song.channelId in channels }.sortedByDescending { it.plays }.map { it.song }.take(SONGS / 3)
            val radios = groupPages.mapNotNull { it.radio }.map { r -> async { runCatching { YouTubeMusic.radio(context, r) }.getOrDefault(emptyList()) } }.awaitAll()
            val songs = interleave(listOf(favourites) + radios).distinctBy { it.id }.take(SONGS)
            val names = groupPages.map { it.name }
            DailyMix(
                MixRef("Daily Mix ${n + 1}", "daily-${n + 1}", null, groupPages[0].pictureUrl ?: songs.firstOrNull()?.thumbnailUrl, songs),
                names.take(2).joinToString(", ") + if (names.size > 2) " e altri" else "",
            )
        }.filter { it.ref.songs.orEmpty().size >= MIN_SONGS } // an artist with no radio (e.g. a meditation channel) makes no real mix
    }

    private fun save(mixes: List<DailyMix>) = JSONObject().put("day", today()).put("mixes", JSONArray(mixes.map {
        JSONObject().put("title", it.ref.title).put("id", it.ref.listId).put("cover", it.ref.thumbnailUrl)
            .put("artists", it.artists).put("songs", it.ref.songs.orEmpty().toJsonArray())
    }))

    private fun load(saved: JSONObject): List<DailyMix> {
        val array = saved.getJSONArray("mixes")
        return (0 until array.length()).map { array.getJSONObject(it) }.map { o ->
            DailyMix(MixRef(o.getString("title"), o.getString("id"), null, o.optString("cover").ifEmpty { null }, o.getJSONArray("songs").toSongs()), o.getString("artists"))
        }
    }
}

/**
 * Artists (most listened first) into at most [maxGroups] groups of at most [maxSize]: an artist joins the first group
 * holding someone similar to them (either way round); otherwise starts a new group while there is room, or is left out.
 */
fun groupArtists(artists: List<String>, similar: Map<String, Set<String>>, maxGroups: Int = 4, maxSize: Int = 3): List<List<String>> {
    fun related(a: String, b: String) = b in similar[a].orEmpty() || a in similar[b].orEmpty()
    val groups = mutableListOf<MutableList<String>>()
    for (artist in artists) {
        val home = groups.firstOrNull { g -> g.size < maxSize && g.any { related(it, artist) } }
        when {
            home != null -> home.add(artist)
            groups.size < maxGroups -> groups.add(mutableListOf(artist))
        }
    }
    return groups
}

/** One from each list in turn (a, b, c, a, b, c…), until all are used up. */
fun <T> interleave(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
