package com.varuna.rustify.bridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.varuna.rustify.audio.AudioBackendSettings
import com.varuna.rustify.audio.YandexAudioSource
import com.varuna.rustify.audio.YandexSettings
import com.varuna.rustify.ui.AppPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object YandexAccountSession {
    var account by mutableStateOf<YandexAccount?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var deviceCode by mutableStateOf<YandexDeviceCode?>(null)
        private set

    val likedTrackIds = mutableStateListOf<String>()
    val isConnected: Boolean get() = account != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var platform: AppPlatform? = null
    private var deviceAuthJob: Job? = null

    fun start(platform: AppPlatform) {
        if (this.platform != null) return
        this.platform = platform
        val token = platform.prefs().getString(YandexSettings.KEY_TOKEN)?.takeIf { it.isNotBlank() } ?: return
        scope.launch {
            busy = true
            try {
                account = CoreRequests.ymSignIn(token)
                refreshLikedTracks()
                AudioBackendSettings.enable(platform.prefs(), YandexAudioSource.ID)
                problem = null
            } catch (e: Exception) {
                account = null
                // A stale token must not survive restart and keep the Yandex backend enabled.
                platform.prefs().remove(YandexSettings.KEY_TOKEN)
                AudioBackendSettings.disable(platform.prefs(), YandexAudioSource.ID)
                problem = e.message ?: "Yandex authorization failed"
            } finally {
                busy = false
            }
        }
    }

    /**
     * Starts Yandex Music's Device Flow. The user signs in on Yandex's page; the app only receives
     * the OAuth token after the user approves the request. Passwords never enter Rustify.
     */
    suspend fun startDeviceAuth(): Boolean {
        val app = platform ?: return false
        deviceAuthJob?.cancel()
        deviceCode = null
        busy = true
        problem = null

        return try {
            val code = CoreRequests.ymDeviceAuthStart()
            deviceCode = code
            runCatching { app.openUrl(code.verificationUrl) }
                .onFailure { problem = "Не удалось открыть страницу Яндекса: ${it.message ?: "ошибка"}" }

            deviceAuthJob = scope.launch {
                try {
                    var remainingSeconds = code.expiresIn.coerceAtLeast(1)
                    val pollInterval = code.interval.coerceAtLeast(1)
                    while (remainingSeconds > 0) {
                        val waitSeconds = pollInterval.coerceAtMost(remainingSeconds)
                        delay(waitSeconds * 1_000L)
                        remainingSeconds -= waitSeconds
                        val result = CoreRequests.ymDeviceAuthPoll(code.deviceCode)
                        if (!result.pending && result.accessToken.isNotBlank()) {
                            deviceCode = null
                            busy = false
                            connect(result.accessToken)
                            return@launch
                        }
                    }
                    deviceCode = null
                    problem = "Время действия кода истекло. Запусти подключение ещё раз."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    deviceCode = null
                    problem = e.message ?: "Не удалось завершить авторизацию Яндекса"
                } finally {
                    if (account == null) busy = false
                }
            }
            true
        } catch (e: Exception) {
            busy = false
            problem = e.message ?: "Не удалось начать авторизацию Яндекса"
            false
        }
    }

    fun cancelDeviceAuth() {
        deviceAuthJob?.cancel()
        deviceAuthJob = null
        deviceCode = null
        busy = false
    }

    suspend fun connect(token: String): Boolean {
        val store = platform?.prefs() ?: return false
        if (token.isBlank()) return false
        busy = true
        problem = null
        return try {
            val connected = CoreRequests.ymSignIn(token.trim())
            store.putString(YandexSettings.KEY_TOKEN, token.trim())
            account = connected
            refreshLikedTracks()
            AudioBackendSettings.enable(store, YandexAudioSource.ID)
            deviceCode = null
            true
        } catch (e: Exception) {
            account = null
            // Do not preserve an old token or leave the provider enabled after rejected credentials.
            store.remove(YandexSettings.KEY_TOKEN)
            AudioBackendSettings.disable(store, YandexAudioSource.ID)
            problem = e.message ?: "Yandex authorization failed"
            false
        } finally {
            busy = false
        }
    }

    private suspend fun refreshLikedTracks() {
        likedTrackIds.clear()
        likedTrackIds.addAll(
            runCatching { CoreRequests.ymLikedTracks() }
                .getOrDefault(emptyList())
                .map { it.substringBefore(":") }
        )
    }

    fun isLiked(trackId: String): Boolean = likedTrackIds.contains(trackId)

    suspend fun toggleLike(trackId: String, albumId: String = ""): Boolean {
        if (!isConnected || trackId.isBlank()) return false
        val liked = !isLiked(trackId)
        val wireId = if (albumId.isBlank()) trackId else "$trackId:$albumId"
        return try {
            CoreRequests.ymLike(wireId, liked)
            if (liked) likedTrackIds.add(trackId) else likedTrackIds.remove(trackId)
            true
        } catch (e: Exception) {
            problem = e.message ?: "Не удалось изменить избранное Яндекс Музыки"
            false
        }
    }

    suspend fun disconnect() {
        deviceAuthJob?.cancel()
        deviceAuthJob = null
        deviceCode = null
        platform?.prefs()?.remove(YandexSettings.KEY_TOKEN)
        account = null
        problem = null
        likedTrackIds.clear()
        busy = false
        runCatching { CoreRequests.ymSignOut() }
    }
}
