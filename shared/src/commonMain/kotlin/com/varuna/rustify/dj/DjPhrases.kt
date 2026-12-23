package com.varuna.rustify.dj

import com.varuna.rustify.platform.defaultLanguage

/**
 * Localized phrases spoken by the DJ. Keep these independent from UI resources because the
 * spoken language can be selected separately from the application language.
 */
object DjPhrases {
    private val MOOD_NAME: Map<String, Map<String, String>> = mapOf(
        "ru" to mapOf(
            "chill" to "что-нибудь спокойное",
            "energetic" to "что-нибудь энергичное",
            "happy" to "что-нибудь позитивное",
            "focus" to "музыку для концентрации",
            "melancholic" to "что-нибудь меланхоличное",
        ),
        "es" to mapOf(
            "chill" to "algo tranquilo",
            "energetic" to "algo con energía",
            "happy" to "buen rollo",
            "focus" to "algo para concentrarte",
            "melancholic" to "algo más melancólico",
        ),
        "en" to mapOf(
            "chill" to "something chill",
            "energetic" to "something energetic",
            "happy" to "some feel-good vibes",
            "focus" to "something to focus",
            "melancholic" to "something more melancholic",
        ),
    )

    private fun lang(voiceLang: String): String {
        val raw = voiceLang.ifBlank { defaultLanguage() }
        val code = raw.substringBefore('-').substringBefore('_').lowercase()
        return if (MOOD_NAME.containsKey(code)) code else "en"
    }

    fun announce(voiceLang: String, moodId: String, first: Boolean): String {
        val l = lang(voiceLang)
        val mood = MOOD_NAME[l]?.get(moodId) ?: moodId
        return when (l) {
            "ru" -> if (first) "Я твой диджей. Начинаем с треков под настроение: $mood." else "Меняем настроение. Теперь $mood."
            "es" -> if (first) "Aquí tu DJ. Empezamos con $mood." else "Cambiamos de rollo: ahora $mood."
            else -> if (first) "Here's your DJ. Let's start with $mood." else "Switching it up: now $mood."
        }
    }

    fun commandResponse(voiceLang: String, action: String): String {
        return when (lang(voiceLang)) {
            "ru" -> when (action) {
                "stopped" -> "Автоматический диджей остановлен."
                "play" -> "Продолжаю воспроизведение."
                "pause" -> "Поставил воспроизведение на паузу."
                "next" -> "Переключаю следующий трек."
                "previous" -> "Возвращаю предыдущий трек."
                "started" -> "Запускаю автоматического диджея."
                "mood" -> "Меняю настроение и подбираю следующую музыку."
                else -> "Сначала запусти автоматического диджея."
            }
            "es" -> when (action) {
                "stopped" -> "El DJ automático se ha detenido."
                "play" -> "Reanudando la reproducción."
                "pause" -> "Pausando la reproducción."
                "next" -> "Pasando a la siguiente canción."
                "previous" -> "Volviendo a la canción anterior."
                "started" -> "Iniciando el DJ automático."
                "mood" -> "Cambiando el ambiente y buscando la siguiente música."
                else -> "Primero inicia el DJ automático."
            }
            else -> when (action) {
                "stopped" -> "The automatic DJ has stopped."
                "play" -> "Resuming playback."
                "pause" -> "Pausing playback."
                "next" -> "Skipping to the next track."
                "previous" -> "Going back to the previous track."
                "started" -> "Starting the automatic DJ."
                "mood" -> "Changing the mood and finding the next music."
                else -> "Start the automatic DJ first."
            }
        }
    }

    fun previewPhrase(voiceLang: String): String = when (lang(voiceLang)) {
        "ru" -> "Привет! Это проверка голоса диджея. Меня хорошо слышно?"
        "es" -> "Hola, esta es una prueba de mi voz. ¿Cómo sueno?"
        else -> "Hi, this is a test of my voice. How do I sound?"
    }
}
