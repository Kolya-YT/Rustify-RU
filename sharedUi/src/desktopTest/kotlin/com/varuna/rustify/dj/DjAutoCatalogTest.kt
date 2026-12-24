package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertEquals

class DjAutoCatalogTest {
    @Test
    fun russianQueriesStayRussianForYoutubeMusicAndYandex() {
        assertEquals("спокойная музыка", djCatalogMoodQuery("ru-RU", "ytm", "chill", "спокойная музыка"))
        assertEquals("спокойная музыка", djCatalogMoodQuery("ru", "yandex", "chill", "спокойная музыка"))
    }

    @Test
    fun everyCatalogueIsTriedWithThePreferredOneFirst() {
        assertEquals(listOf("ytm", "spotify", "yandex"), djCatalogSearchOrder("ytm"))
        assertEquals(listOf("yandex", "spotify", "ytm"), djCatalogSearchOrder("yandex"))
        assertEquals(listOf("spotify", "ytm", "yandex"), djCatalogSearchOrder("spotify"))
    }

    @Test
    fun spotifyKeepsItsEditorialPlaylistQuery() {
        assertEquals("chill", djCatalogMoodQuery("ru-RU", "spotify", "chill", "спокойная музыка"))
    }

    @Test
    fun nonRussianLanguageKeepsCanonicalQueryAcrossCatalogues() {
        assertEquals("chill", djCatalogMoodQuery("en-US", "ytm", "chill", "спокойная музыка"))
        assertEquals("chill", djCatalogMoodQuery("es", "yandex", "chill", "спокойная музыка"))
    }
}
