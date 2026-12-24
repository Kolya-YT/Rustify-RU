package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DjSearchRelevanceTest {
    @Test
    fun russianArtistNamesMatchExactlyWithoutLosingYo() {
        assertTrue(djArtistNameMatches("Кино", "кино"))
        assertTrue(djArtistNameMatches("Ёлка", "елка"))
        assertFalse(djArtistNameMatches("Кино", "Киношники"))
        assertFalse(djArtistNameMatches("Мумий Тролль", "Кино"))
    }

    @Test
    fun trackSearchRequiresRequestedTitleRatherThanAnyTopResult() {
        assertTrue(djTrackTitleMatches("Группа крови", "Кино - Группа крови"))
        assertTrue(djTrackTitleMatches("Группа крови (Remastered)", "Группа крови"))
        assertFalse(djTrackTitleMatches("Звезда по имени Солнце", "Группа крови"))
    }
}
