package com.varuna.rustify.dj

/**
 * Deterministic commands understood by the DJ before a phrase is sent to the recommendation model.
 * Keep this deliberately conservative: only explicit transport phrases control playback.
 */
sealed interface DjVoiceCommand {
    data object Play : DjVoiceCommand
    data object Pause : DjVoiceCommand
    data object Next : DjVoiceCommand
    data object Previous : DjVoiceCommand
    data object StopDj : DjVoiceCommand
    data class Recommendation(val request: String) : DjVoiceCommand
}

object DjVoiceCommands {
    private val play = listOf("включи музыку", "продолжи", "возобнови", "play music", "resume playback")
    private val pause = listOf("пауза", "поставь на паузу", "приостанови", "pause", "stop playback")
    private val next = listOf("следующий трек", "следующая песня", "переключи трек", "дальше", "next track", "skip")
    private val previous = listOf("предыдущий трек", "предыдущая песня", "верни предыдущий", "previous track", "go back")
    private val stopDj = listOf("выключи диджея", "останови диджея", "останови dj", "stop dj", "turn off dj")

    fun parse(phrase: String): DjVoiceCommand {
        val normalized = phrase.trim().lowercase()
            .replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            .replace(Regex("[!?.,;:]+"), " ")
            .replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return DjVoiceCommand.Recommendation("")
        fun matches(commands: List<String>) = commands.any { normalized == it || normalized.startsWith("$it ") }
        return when {
            matches(stopDj) -> DjVoiceCommand.StopDj
            matches(next) -> DjVoiceCommand.Next
            matches(previous) -> DjVoiceCommand.Previous
            matches(pause) -> DjVoiceCommand.Pause
            matches(play) -> DjVoiceCommand.Play
            else -> DjVoiceCommand.Recommendation(phrase.trim())
        }
    }
}
