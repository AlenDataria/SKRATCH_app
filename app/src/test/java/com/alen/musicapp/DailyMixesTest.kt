package com.alen.musicapp

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyMixesTest {
    @Test
    fun similarArtistsShareAMix() {
        // Dalla and De Gregori are similar (only one side says so); Sfera and Tedua too; Battisti stands alone.
        val similar = mapOf("dalla" to setOf("degregori"), "tedua" to setOf("sfera"))
        val groups = groupArtists(listOf("dalla", "sfera", "degregori", "tedua", "battisti"), similar)
        assertEquals(listOf(listOf("dalla", "degregori"), listOf("sfera", "tedua"), listOf("battisti")), groups)
    }

    @Test
    fun limitsGroupsAndTheirSize() {
        val allSimilar = mapOf("a" to setOf("b", "c", "d"))
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d")), groupArtists(listOf("a", "b", "c", "d"), allSimilar))
        // With no room for a new group, an artist with no similar group is left out.
        assertEquals(listOf(listOf("a"), listOf("b")), groupArtists(listOf("a", "b", "c"), emptyMap(), maxGroups = 2))
    }

    @Test
    fun interleavesUntilAllAreUsed() {
        assertEquals(listOf(1, 10, 2, 20, 3), interleave(listOf(listOf(1, 2, 3), listOf(10, 20))))
        assertEquals(emptyList<Int>(), interleave(emptyList<List<Int>>()))
    }
}
