package com.varuna.rustify.dj

/**
 * Deterministic transport commands are handled before sending free-form requests to the DJ model.
 * Keep recommendation phrases distinct from transport actions to avoid surprising playback changes.
 */
sealed interface DjVoiceCommand {
    data object Play : DjVoiceCommand
    data object Pause : DjVoiceCommand
    data object Next : DjVoiceCommand
    data object Previous : DjVoiceCommand
    data object StopDj : DjVoiceCommand
    data object StartDj : DjVoiceCommand
    data object ChangeMood : DjVoiceCommand
    data class Recommendation(val request: String) : DjVoiceCommand
}

object DjVoiceCommands {
    private val play = listOf(
        "включи музыку", "продолжи", "продолжай", "возобнови", "возобнови воспроизведение",
        "play music", "resume playback", "resume", "start playback"
    )
    private val pause = listOf(
        "пауза", "поставь на паузу", "приостанови", "останови музыку", "pause", "pause playback", "stop playback"
    )
    private val next = listOf(
        "следующий трек", "следующая песня", "следующую", "переключи трек", "переключи песню",
        "дальше", "пропусти", "пропусти трек", "next track", "next song", "skip", "skip track"
    )
    private val previous = listOf(
        "предыдущий трек", "предыдущая песня", "предыдущую", "верни предыдущий", "назад",
        "previous track", "previous song", "go back"
    )
    private val stopDj = listOf(
        "выключи диджея", "останови диджея", "выключи dj", "останови dj",
        "stop dj", "turn off dj", "disable dj"
    )
    private val startDj = listOf(
        "запусти диджея", "включи диджея", "запусти автодиджея", "включи автодиджея",
        "start dj", "turn on dj", "enable dj"
    )
    private val changeMood = listOf(
        "смени настроение", "измени настроение", "следующее настроение", "другую атмосферу",
        "change mood", "next mood", "switch the mood"
    )

    fun parse(phrase: String): DjVoiceCommand {
        val normalized = phrase.trim().lowercase()
            .replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            .replace(Regex("[!?.,;:]+"), " ")
            .replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return DjVoiceCommand.Recommendation("")
        fun matches(commands: List<String>) = commands.any { normalized == it || normalized.startsWith("$it ") }
        return when {
            matches(stopDj) -> DjVoiceCommand.StopDj
            matches(startDj) -> DjVoiceCommand.StartDj
            matches(changeMood) -> DjVoiceCommand.ChangeMood
            matches(next) -> DjVoiceCommand.Next
            matches(previous) -> DjVoiceCommand.Previous
            matches(pause) -> DjVoiceCommand.Pause
            matches(play) -> DjVoiceCommand.Play
            else -> DjVoiceCommand.Recommendation(phrase.trim())
        }
    }
}
