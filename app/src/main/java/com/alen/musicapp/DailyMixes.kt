package com.alen.musicapp

import android.content.Context
import android.util.Log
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
import java.util.Calendar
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
    private const val DISCOVER_SEEDS = 10

    private val _mixes = MutableStateFlow<List<DailyMix>>(emptyList())
    val mixes: StateFlow<List<DailyMix>> = _mixes.asStateFlow()

    private val _discover = MutableStateFlow<DailyMix?>(null)
    /** "Scopri la settimana": songs never heard, remade every Monday. */
    val discover: StateFlow<DailyMix?> = _discover.asStateFlow()

    private var refreshing = false

    private fun file(context: Context) = File(context.filesDir, "daily_mixes.json")

    private fun discoverFile(context: Context) = File(context.filesDir, "discover.json")

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    // Weeks start on Monday, as in Italy: "2026-W50".
    private fun week() = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        minimalDaysInFirstWeek = 4
    }.let { "${it.weekYear}-W${it.get(Calendar.WEEK_OF_YEAR)}" }

    /**
     * Shows the saved mixes at once, then remakes the Daily Mixes if they are from another day and Scopri
     * if it is from another week (needs the network, ~5-15 s). Yesterday's are better than nothing meanwhile.
     */
    fun refresh(context: Context, scope: CoroutineScope) {
        if (refreshing) return
        refreshing = true
        scope.launch(Dispatchers.IO) {
            try {
                renew(context, file(context), today(), { _mixes.value = it }) { build(context) }
                renew(context, discoverFile(context), week(), { _discover.value = it.firstOrNull() }) { listOfNotNull(buildDiscover(context)) }
            } finally {
                refreshing = false
            }
        }
    }

    // A broken file is just remade; no network or a YouTube change keeps what is shown, and retries at the next start.
    private suspend fun renew(context: Context, file: File, period: String, show: (List<DailyMix>) -> Unit, make: suspend () -> List<DailyMix>) {
        val saved = runCatching { JSONObject(file.readText()) }.getOrNull()
        saved?.let { runCatching { load(it) }.getOrNull() }?.let(show)
        if (saved?.optString("day") == period) return
        val made = runCatching { make() }.getOrElse { Log.w(TAG, "Mix non rifatti: ${file.name}", it); return }
        if (made.isEmpty()) return
        show(made)
        file.writeText(save(made, period).toString())
    }

    private suspend fun buildDiscover(context: Context): DailyMix? = coroutineScope {
        PlayStats.load(context)
        Playlists.load(context)
        val stats = PlayStats.all.value.values
        val liked = Likes.songs(Playlists.all.value)
        // Seeds: the songs loved most, the newest likes first, then the most listened.
        val seeds = (liked.reversed() + stats.sortedByDescending { it.plays - it.skips / 2.0 }.map { it.song }).distinctBy { it.id }.take(DISCOVER_SEEDS)
        val radios = seeds.map { async { runCatching { YouTubeMusic.radio(context, MixRef.of(it)) }.getOrDefault(emptyList()) } }.awaitAll()
        val songs = rankDiscoveries(radios, known = stats.map { it.song.id }.toSet() + liked.map { it.id })
        Log.i(TAG, "Scopri: ${seeds.size} brani di partenza, ${songs.size} brani nuovi")
        if (songs.size < MIN_SONGS) null
        else DailyMix(MixRef("Scopri la settimana", "discover", null, songs.first().thumbnailUrl, songs), "Brani nuovi per te, ogni lunedì")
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

    private fun save(mixes: List<DailyMix>, period: String) = JSONObject().put("day", period).put("mixes", JSONArray(mixes.map {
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

/**
 * Scopri's ranking: songs not [known] (heard, skipped or liked), those found in more radios first (close to more of
 * the user's tastes; ties keep the radios' order), at most [perArtist] per artist so one artist can't take over.
 */
fun rankDiscoveries(radios: List<List<Song>>, known: Set<String>, perArtist: Int = 2, size: Int = 30): List<Song> {
    val found = radios.flatMap { radio -> radio.distinctBy { it.id } }.filter { it.id !in known }.groupBy { it.id }
    val perArtistSoFar = mutableMapOf<String, Int>()
    return found.values.sortedByDescending { it.size }.map { it.first() }
        .filter { song -> perArtistSoFar.merge(song.artist.lowercase(), 1, Int::plus)!! <= perArtist }
        .take(size)
}

/** One from each list in turn (a, b, c, a, b, c…), until all are used up. */
fun <T> interleave(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
