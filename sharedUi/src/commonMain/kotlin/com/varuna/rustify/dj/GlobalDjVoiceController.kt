package com.varuna.rustify.dj

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.platform.currentTimeMillis
import com.varuna.rustify.player.LocalPlayer
import com.varuna.rustify.ui.LocalAppPlatform
import com.varuna.rustify.ui.LocalAppServices
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Application-wide voice command listener. It lives beside the navigation host, so changing tabs
 * does not destroy the microphone session. A wake word is mandatory outside the DJ screen to avoid
 * reacting to ordinary conversation picked up by the microphone.
 */
@Composable
fun GlobalDjVoiceController(
    enabled: Boolean,
    spotifyRepo: SpotifyRepository,
    ytmRepo: YtMusicRepository,
    yandexRepo: YandexMusicRepository,
) {
    val platform = LocalAppPlatform.current
    val services = LocalAppServices.current
    val player = LocalPlayer.current
    val listener = services.rememberDjListener()
    val language = DjSettings.voiceLanguage(platform)
    val voiceEnabled = enabled && DjSettings.voiceControlEnabled(platform)

    LaunchedEffect(listener, voiceEnabled, language, spotifyRepo, ytmRepo, yandexRepo) {
        if (!voiceEnabled || !listener.isAvailable()) return@LaunchedEffect
        var awaitingCommandUntil = 0L
        while (isActive) {
            val phrase = suspendCancellableCoroutine<String?> { continuation ->
                listener.listen(
                    languageTag = language,
                    onResult = { if (continuation.isActive) continuation.resume(it) },
                    onError = { if (continuation.isActive) continuation.resume(null) },
                )
                continuation.invokeOnCancellation { listener.stop() }
            }

            if (phrase == null && !listener.isAvailable()) {
                platform.toast("Доступ к микрофону не предоставлен. Разреши его в настройках приложения.")
                return@LaunchedEffect
            }
            val now = currentTimeMillis()
            val command = when {
                !phrase.isNullOrBlank() && DjVoiceCommands.hasWakeWord(phrase) -> DjVoiceCommands.parse(phrase)
                !phrase.isNullOrBlank() && awaitingCommandUntil >= now -> DjVoiceCommands.parse(phrase).also { awaitingCommandUntil = 0L }
                else -> null
            }
            if (command != null) {
                when (command) {
                    DjVoiceCommand.WakeUp -> {
                        awaitingCommandUntil = now + 6_000L
                        services.djVoice.speak("Слушаю.")
                    }
                    DjVoiceCommand.Play -> {
                        player.play()
                        services.djVoice.speak("Включаю музыку.")
                    }
                    DjVoiceCommand.Pause -> {
                        player.pause()
                        services.djVoice.speak("Пауза.")
                    }
                    DjVoiceCommand.Next -> {
                        if (DjAutoController.isActive) DjAutoController.next() else player.skipToNext()
                        services.djVoice.speak("Следующий трек.")
                    }
                    DjVoiceCommand.Previous -> {
                        player.skipToPrevious()
                        services.djVoice.speak("Предыдущий трек.")
                    }
                    DjVoiceCommand.StopDj -> {
                        DjAutoController.stop()
                        services.djVoice.speak("Диджей остановлен.")
                    }
                    DjVoiceCommand.StartDj -> {
                        val favorites: suspend () -> List<com.varuna.rustify.bridge.FullTrack> = {
                            spotifyRepo.likedTracks.toList().ifEmpty {
                                runCatching { spotifyRepo.getSavedTracks(limit = 50).items }.getOrDefault(emptyList())
                            }
                        }
                        DjAutoController.start(platform, player, services.djVoice, spotifyRepo, favorites)
                        services.djVoice.speak("Диджей запущен.")
                    }
                    DjVoiceCommand.ChangeMood -> {
                        if (DjAutoController.isActive) {
                            DjAutoController.next()
                            services.djVoice.speak("Меняю настроение.")
                        } else services.djVoice.speak("Автодиджей сейчас не запущен.")
                    }
                    is DjVoiceCommand.Recommendation -> if (command.request.isNotBlank()) {
                        runCatching {
                            val result = DjEngine(
                                platform = platform,
                                repo = spotifyRepo,
                                localProvider = { services.localDjProvider() },
                                ytmRepo = ytmRepo,
                                yandexRepo = yandexRepo,
                                musicCatalog = DjSettings.musicCatalog(platform),
                            ).run(
                                request = command.request,
                                nowPlaying = player.state.value.currentTrack,
                                queue = player.state.value.queue,
                            )
                            if (result.tracks.isNotEmpty()) {
                                player.loadPlaylist(result.tracks, 0)
                                services.djVoice.speak(result.intro)
                            } else {
                                services.djVoice.speak("Не нашёл подходящие треки.")
                            }
                        }.onFailure {
                            platform.toast(it.message ?: "Не удалось выполнить команду.")
                        }
                    }
                }
                // Do not immediately feed the assistant's own TTS output back into recognition.
                delay(1_200)
            } else {
                delay(250)
            }
        }
    }

    DisposableEffect(listener) {
        onDispose { listener.stop() }
    }
}
