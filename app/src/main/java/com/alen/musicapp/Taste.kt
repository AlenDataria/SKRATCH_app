package com.alen.musicapp

import android.content.Context

/**
 * How much the user likes each artist, from what they do in the app: listens, minus half the skips,
 * plus 3 for each liked song. Used to put their artists first in Search.
 */
object Taste {
    /** Artists with a positive score, best first, as display name → score. */
    fun artists(context: Context): List<Pair<String, Double>> {
        PlayStats.load(context)
        Playlists.load(context)
        val scores = mutableMapOf<String, Double>()
        val names = mutableMapOf<String, String>() // lowercase → as first written
        fun add(byline: String, points: Double) = splitArtists(byline).forEach { name ->
            scores.merge(name.lowercase(), points, Double::plus)
            names.putIfAbsent(name.lowercase(), name)
        }
        PlayStats.all.value.values.forEach { add(it.song.artist, it.plays - it.skips / 2.0) }
        Likes.songs(Playlists.all.value).forEach { add(it.artist, 3.0) }
        return scores.filterValues { it > 0 }.entries.sortedByDescending { it.value }.map { names.getValue(it.key) to it.value }
    }
}

// "22simba e Promessa", "Night Skinny, Promessa & Lubi", "Carl Brave x Franco126", "Guè feat. Marracash": each name.
// A channel "Lucio Dalla - Topic" is the artist Lucio Dalla.
fun splitArtists(byline: String): List<String> =
    byline.removeSuffix(" - Topic").split(Regex(",| e | & | x | feat\\.? | ft\\.? | con ", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }

/** The user's liking for whoever is in this byline: the sum of their artists' scores (lowercase name → score). */
fun tasteOf(byline: String, taste: Map<String, Double>) = splitArtists(byline).sumOf { taste[it.lowercase()] ?: 0.0 }

/**
 * The results with the user's artists first; YouTube's order stays among equals. A best match by an artist the user
 * never hears gives way to one of their artists found in the results.
 */
fun MusicSearch.personalized(taste: Map<String, Double>): MusicSearch {
    // An artist by name; an album or playlist by its subtitle ("Album • Lucio Dalla • 1987").
    fun score(item: HomeItem) = if (item.artist != null) tasteOf(item.ref.title, taste) else item.subtitle.split(" • ").sumOf { tasteOf(it, taste) }
    val songs = songs.sortedByDescending { tasteOf(it.artist, taste) }
    val others = others.sortedByDescending(::score)
    val topScore = topSong?.let { tasteOf(it.artist, taste) } ?: top?.let(::score) ?: 0.0
    val favourite = others.firstOrNull { it.artist != null && score(it) > topScore }
    return if (favourite != null) MusicSearch(null, favourite, songs, others - favourite) else MusicSearch(topSong, top, songs, others)
}
