package com.alen.musicapp

import org.junit.Assert.assertEquals
import org.junit.Test

class TasteTest {
    private fun song(id: String, artist: String) = Song(id, id, artist, null, "")
    private fun artist(name: String) = HomeItem(MixRef(name, "", null), "Artista", Artist("UC$name", name))

    @Test
    fun splitsBylinesIntoArtists() {
        assertEquals(listOf("22simba", "Promessa"), splitArtists("22simba e Promessa"))
        assertEquals(listOf("Night Skinny", "Promessa", "Lubi"), splitArtists("Night Skinny, Promessa & Lubi"))
        assertEquals(listOf("Carl Brave", "Franco126"), splitArtists("Carl Brave x Franco126"))
        assertEquals(listOf("Lucio Dalla"), splitArtists("Lucio Dalla - Topic"))
    }

    @Test
    fun theUsersArtistsComeFirst() {
        val taste = mapOf("18k" to 5.0)
        val search = MusicSearch(
            topSong = song("top", "18 Karat"),
            top = null,
            songs = listOf(song("a", "18 Karat"), song("b", "22simba e 18K"), song("c", "Altro")),
            others = listOf(artist("18 Karat"), artist("18K")),
        )
        val mine = search.personalized(taste)
        assertEquals(listOf("b", "a", "c"), mine.songs.map { it.id })
        // The best match was by an artist never heard: 18K, found among the results, takes its place.
        assertEquals(null, mine.topSong)
        assertEquals("18K", mine.top?.ref?.title)
        assertEquals(listOf("18 Karat"), mine.others.map { it.ref.title })
    }

    @Test
    fun withNoTasteNothingMoves() {
        val search = MusicSearch(song("top", "X"), null, listOf(song("a", "A"), song("b", "B")), listOf(artist("C")))
        val same = search.personalized(emptyMap())
        assertEquals(listOf("a", "b"), same.songs.map { it.id })
        assertEquals("top", same.topSong?.id)
    }
}
