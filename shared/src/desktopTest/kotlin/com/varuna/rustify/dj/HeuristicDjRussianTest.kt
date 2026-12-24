package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class HeuristicDjRussianTest {
    private val context = DjContext(
        topArtists = emptyList(),
        topTracks = emptyList(),
        nowPlaying = null,
        queuePreview = emptyList(),
        language = "ru"
    )

    @Test
    fun russian_chill_request_is_understood_and_keeps_russian_intro() = runBlocking {
        val plan = HeuristicDjProvider().plan(context, "Подбери спокойную музыку для вечера")
        assertTrue(plan.seeds.any { it.type == DjSeed.Type.MOOD && it.value == "спокойная музыка" })
        assertTrue(plan.intro.any { it in 'А'..'я' })
    }

    @Test
    fun russian_rock_request_becomes_a_genre_search_not_an_artist() = runBlocking {
        val plan = HeuristicDjProvider().plan(context, "Подбери русский рок")
        assertTrue(plan.seeds.any { it.type == DjSeed.Type.MOOD && it.value == "русский рок" })
        assertTrue(plan.seeds.none { it.type == DjSeed.Type.ARTIST })
    }

    @Test
    fun russian_artist_request_is_preserved_as_the_search_seed() = runBlocking {
        val plan = HeuristicDjProvider().plan(context, "Подбери песни группы Кино")
        assertEquals("Кино", plan.seeds.first { it.type == DjSeed.Type.ARTIST }.value)
        assertTrue(plan.seeds.any { it.type == DjSeed.Type.ARTIST })
    }
}
