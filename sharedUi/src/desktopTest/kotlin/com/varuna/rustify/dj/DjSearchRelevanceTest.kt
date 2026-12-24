package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SimpleArtist

class DjSearchRelevanceTest {
    @Test
    fun russianArtistNamesMatchExactlyWithoutLosingYo() {
        assertTrue(djArtistNameMatches("Кино", "кино"))
        assertTrue(djArtistNameMatches("Ёлка", "елка"))
        assertFalse(djArtistNameMatches("Кино", "Киношники"))
        assertFalse(djArtistNameMatches("Мумий Тролль", "Кино"))
    }

    @Test
    fun sameSongFromDifferentProvidersHasSameIdentity() {
        val spotify = FullTrack(id = "spotify:123", name = "Группа крови", artists = listOf(SimpleArtist(name = "Кино")))
        val ytm = FullTrack(id = "ytm:abc", name = "Группа крови", artists = listOf(SimpleArtist(name = "КИНО")))
        assertEquals(djTrackIdentity(spotify), djTrackIdentity(ytm))
    }

    @Test
    fun trackSearchRequiresRequestedTitleRatherThanAnyTopResult() {
        assertTrue(djTrackTitleMatches("Группа крови", "Кино - Группа крови"))
        assertTrue(djTrackTitleMatches("Группа крови (Remastered)", "Группа крови"))
        assertFalse(djTrackTitleMatches("Звезда по имени Солнце", "Группа крови"))
    }
}
