// sharedUi/src/desktopTest/kotlin/com/varuna/rustify/dj/HeuristicDjProviderTest.kt
package com.varuna.rustify.dj

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeuristicDjProviderTest {
    private val playing = DjContext(emptyList(), emptyList(), nowPlaying = "Rick Astley — Never Gonna Give You Up", queuePreview = emptyList(), language = "en")

    private suspend fun seeds(request: String) = HeuristicDjProvider().plan(playing, request).seeds

    @Test
    fun whatItDoesNotRecogniseIsStillWhatWasAskedFor() = runBlocking {
        assertEquals(listOf(DjSeed(DjSeed.Type.QUERY, "Sunset drive")), seeds(" Sunset drive "))
    }

    @Test
    fun aMoodAnArtistAndNothingAreWhatTheyWere() = runBlocking {
        assertEquals(listOf(DjSeed(DjSeed.Type.MOOD, "chill")), seeds("something chill"))
        assertEquals(listOf(DjSeed(DjSeed.Type.ARTIST, "Radiohead")), seeds("more like Radiohead"))
        assertEquals(listOf(DjSeed(DjSeed.Type.TRACK, playing.nowPlaying!!)), seeds(""))
    }
    @Test
    fun russianDiscoveryAddsALocalLanguageSeedWithoutDroppingRecentArtists() = runBlocking {
        val context = DjContext(
            topArtists = listOf("Кино", "Мумий Тролль"),
            topTracks = listOf("Кино — Группа крови"),
            nowPlaying = null,
            queuePreview = emptyList(),
            language = "ru"
        )
        val seeds = HeuristicDjProvider().plan(context, "discover new music").seeds
        assertTrue(DjSeed(DjSeed.Type.ARTIST, "Кино") in seeds)
        assertTrue(DjSeed(DjSeed.Type.MOOD, "русская музыка") in seeds)
    }

    @Test
    fun nonRussianDiscoveryDoesNotForceRussianLanguage() = runBlocking {
        val context = playing.copy(topArtists = listOf("Radiohead"), language = "en")
        val seeds = HeuristicDjProvider().plan(context, "discover new music").seeds
        assertTrue(DjSeed(DjSeed.Type.ARTIST, "Radiohead") in seeds)
        assertTrue(DjSeed(DjSeed.Type.MOOD, "English music") in seeds)
        assertFalse(seeds.any { it.value == "русская музыка" })
    }

}