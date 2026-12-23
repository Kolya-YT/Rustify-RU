package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DjPhrasesTest {
    @Test fun russianAnnouncementsAndPreviewAreRussian() {
        assertTrue(DjPhrases.announce("ru-RU", "chill", true).contains("спокойное"))
        assertTrue(DjPhrases.announce("ru", "energetic", false).contains("энергичное"))
        assertTrue(DjPhrases.previewPhrase("ru-RU").contains("Привет"))
    }

    @Test fun commandResponsesFollowSelectedLanguage() {
        assertTrue(DjPhrases.commandResponse("ru", "started").contains("Запускаю"))
        assertTrue(DjPhrases.commandResponse("en", "started").contains("Starting"))
        assertTrue(DjPhrases.commandResponse("es", "stopped").contains("detenido"))
    }
}
