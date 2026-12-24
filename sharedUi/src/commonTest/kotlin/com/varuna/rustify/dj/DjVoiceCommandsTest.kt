package com.varuna.rustify.dj

import kotlin.test.Test
import kotlin.test.assertEquals

class DjVoiceCommandsTest {
    @Test fun recognizesRussianTransportCommands() {
        assertEquals(DjVoiceCommand.Play, DjVoiceCommands.parse("Продолжи музыку"))
        assertEquals(DjVoiceCommand.Pause, DjVoiceCommands.parse("Пауза"))
        assertEquals(DjVoiceCommand.Next, DjVoiceCommands.parse("Следующий трек"))
        assertEquals(DjVoiceCommand.Previous, DjVoiceCommands.parse("Предыдущая песня"))
        assertEquals(DjVoiceCommand.StopDj, DjVoiceCommands.parse("Выключи диджея"))
        assertEquals(DjVoiceCommand.StartDj, DjVoiceCommands.parse("Запусти автодиджея"))
        assertEquals(DjVoiceCommand.ChangeMood, DjVoiceCommands.parse("Смени настроение"))
    }

    @Test fun recognizesEnglishTransportCommands() {
        assertEquals(DjVoiceCommand.Play, DjVoiceCommands.parse("Resume playback"))
        assertEquals(DjVoiceCommand.Pause, DjVoiceCommands.parse("Pause"))
        assertEquals(DjVoiceCommand.Next, DjVoiceCommands.parse("Next track"))
        assertEquals(DjVoiceCommand.Previous, DjVoiceCommands.parse("Go back"))
        assertEquals(DjVoiceCommand.StartDj, DjVoiceCommands.parse("Start DJ"))
    }

    @Test fun wakeWordIsRequiredAndRemovedBeforeCommandParsing() {
        assertEquals(true, DjVoiceCommands.hasWakeWord("Раст, пауза"))
        assertEquals(false, DjVoiceCommands.hasWakeWord("пауза"))
        assertEquals(DjVoiceCommand.WakeUp, DjVoiceCommands.parse("Раст"))
        assertEquals(DjVoiceCommand.Pause, DjVoiceCommands.parse("Эй, Раст, поставь на паузу"))
        assertEquals(DjVoiceCommand.Recommendation("подбери энергичный рок"), DjVoiceCommands.parse("Раст, подбери энергичный рок"))
    }

    @Test fun recommendationPhrasesAreNotMistakenForTransport() {
        assertEquals(DjVoiceCommand.Recommendation("включи что-нибудь энергичное"),
            DjVoiceCommands.parse("включи что-нибудь энергичное"))
        assertEquals(DjVoiceCommand.Recommendation("поставь музыку для поездки"),
            DjVoiceCommands.parse("поставь музыку для поездки"))
    }
}
