// shared/src/commonMain/kotlin/com/varuna/rustify/bridge/CoreRequests.kt
package com.varuna.rustify.bridge

import com.varuna.rustify.metrics.PlayEvent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** What Home offers again (`core_engine/src/metrics/again.rs`). */
@Serializable
data class ListenAgain(val songs: List<PlayEvent> = emptyList(), val shortcuts: List<Shortcut> = emptyList()) {
    @Serializable
    data class Shortcut(
        /** `album` or `artist`. */
        val kind: String = "",
        val id: String = "",
        val name: String = "",
        val subtitle: String = "",
        val imageUrl: String = "",
        /** The id is YouTube Music's, which nothing in it says. */
        val youtubeMusic: Boolean = false,
    )
}

/** What opens and writes the encrypted Drive copy; kept by a device instead of the passphrase. */
@Serializable
data class BackupKey(val key: String = "", val salt: String = "", val cost: Cost = Cost()) {
    @Serializable
    data class Cost(val memoryKib: Int = 0, val passes: Int = 0, val lanes: Int = 0)
}

/** Yandex Music OAuth device code; the password is entered only on Yandex's page. */
@Serializable
data class YandexDeviceCode(
    val deviceCode: String = "",
    val userCode: String = "",
    val verificationUrl: String = "https://oauth.yandex.ru/device",
    val interval: Long = 5,
    val expiresIn: Long = 300,
)

/** One response from polling Yandex OAuth's device grant. */
@Serializable
data class YandexDeviceAuthPoll(
    val pending: Boolean = false,
    val accessToken: String = "",
)

/** Whose YouTube Music account it is. */
@Serializable
data class YtmAccount(val name: String = "", val handle: String = "", val imageUrl: String = "")

/** The account's library; [missing] names the parts that could not be read this time. */
@Serializable
data class YtmAccountLibrary(
    val tracks: List<YtmTrack> = emptyList(),
    val albums: List<YtmAlbumSlim> = emptyList(),
    val artists: List<YtmArtistItem> = emptyList(),
    val playlists: List<YtmPlaylist> = emptyList(),
    val missing: List<String> = emptyList(),
)

/**
 * The core's `request` module (`core_engine/src/request.rs`), one function per method. Each throws a
 * [SpotifyEngineException] carrying the failure's kind, so `classifyError` and `retrying` read it as
 * they read every other bridge's.
 */
object CoreRequests {
    @Serializable private data class Text(val text: String = "")
    @Serializable private data class Id(val id: String = "")

    private suspend fun ask(method: String, build: JsonObjectBuilder.() -> Unit = {}): String =
        NativeEngine.request(method, buildJsonObject(build).toString())

    /** For a method whose only answer is that it worked. */
    private suspend fun done(method: String, build: JsonObjectBuilder.() -> Unit = {}) {
        decodeCheckedWire<JsonObject>(ask(method, build))
    }

    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
    private fun key(key: BackupKey) = RustifyJson.encodeToJsonElement(BackupKey.serializer(), key)

    /** Each line in Latin letters, or null where it already is (or in a script the core does not read). */
    suspend fun romanize(lines: List<String>): List<String?> =
        (RustifyJson.parseToJsonElement(ask("romanize") { put("lines", strings(lines)) }) as? JsonArray)
            ?.map { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.size == lines.size }
            ?: List(lines.size) { null }

    suspend fun listenAgain(zoneJson: String, songs: Int, shortcuts: Int): ListenAgain =
        decodeCheckedWire(ask("listenAgain") {
            put("zone", RustifyJson.parseToJsonElement(zoneJson))
            put("songs", songs)
            put("shortcuts", shortcuts)
        })

    /** The key for [passphrase]: the one [copy] was written with (fails if it does not open it), or a new one. */
    suspend fun backupKey(passphrase: String, copy: String?): BackupKey =
        decodeCheckedWire(ask("backupKey") { put("passphrase", passphrase); put("copy", copy) })

    suspend fun backupSeal(key: BackupKey, text: String): String =
        decodeCheckedWire<Text>(ask("backupSeal") { put("key", key(key)); put("text", text) }).text

    suspend fun backupOpen(key: BackupKey, text: String): String =
        decodeCheckedWire<Text>(ask("backupOpen") { put("key", key(key)); put("text", text) }).text

    suspend fun devicesNewKey(): String =
        (decodeCheckedWire<JsonObject>(ask("devicesNewKey"))["key"] as? JsonPrimitive)?.contentOrNull
            ?: throw SpotifyEngineException("the core made no key")

    suspend fun devicesJoin(config: JsonObject) = done("devicesJoin") { put("config", config) }

    /** What the other devices said within [timeoutMs]. */
    suspend fun devicesPoll(timeoutMs: Int): List<JsonObject> =
        (RustifyJson.parseToJsonElement(ask("devicesPoll") { put("timeoutMs", timeoutMs) }) as? JsonArray)
            .orEmpty().filterIsInstance<JsonObject>()

    suspend fun devicesPublish(status: JsonObject) = done("devicesPublish") { put("status", status) }
    suspend fun devicesSend(to: String, body: JsonElement) = done("devicesSend") { put("to", to); put("body", body) }
    suspend fun devicesLeave() = done("devicesLeave")

    /** One song by its video id. */
    suspend fun ytmTrack(id: String): YtmTrack = decodeCheckedWire(ask("ytmTrack") { put("id", id) })
    suspend fun ytmRadio(seeds: List<String>): List<YtmTrack> = decodeCheckedWire(ask("ytmRadio") { put("seeds", strings(seeds)) })

    suspend fun ytmSignIn(cookie: String): YtmAccount = decodeCheckedWire(ask("ytmSignIn") { put("cookie", cookie) })
    suspend fun ytmSignOut() = done("ytmSignOut")
    suspend fun ytmLibrary(): YtmAccountLibrary = decodeCheckedWire(ask("ytmLibrary"))
    suspend fun ytmPlaylist(id: String): YtmPlaylist = decodeCheckedWire(ask("ytmPlaylist") { put("id", id) })
    suspend fun ytmLike(videoId: String, liked: Boolean) = done("ytmLike") { put("videoId", videoId); put("liked", liked) }
    suspend fun ytmCreatePlaylist(title: String, videoIds: List<String>): String =
        decodeCheckedWire<Id>(ask("ytmCreatePlaylist") { put("title", title); put("videoIds", strings(videoIds)) }).id
    suspend fun ytmAddToPlaylist(id: String, videoIds: List<String>) =
        done("ytmAddToPlaylist") { put("id", id); put("videoIds", strings(videoIds)) }

    suspend fun ymDeviceAuthStart(): YandexDeviceCode = decodeCheckedWire(ask("ymDeviceAuthStart"))
    suspend fun ymDeviceAuthPoll(deviceCode: String): YandexDeviceAuthPoll =
        decodeCheckedWire(ask("ymDeviceAuthPoll") { put("deviceCode", deviceCode) })
    suspend fun ymSignIn(token: String): YandexAccount = decodeCheckedWire(ask("ymSignIn") { put("token", token) })
    suspend fun ymSignOut() = done("ymSignOut")
    suspend fun ymSearch(query: String): YandexSearchResults = decodeCheckedWire(ask("ymSearch") { put("query", query) })
    suspend fun ymSimilar(id: String): YandexSearchResults = decodeCheckedWire(ask("ymSimilar") { put("id", id) })
    suspend fun ymTrack(id: String): YandexTrack = decodeCheckedWire(ask("ymTrack") { put("id", id) })
    suspend fun ymStream(id: String): YandexStream = decodeCheckedWire(ask("ymStream") { put("id", id) })
    suspend fun ymLike(trackId: String, liked: Boolean) = done("ymLike") { put("trackId", trackId); put("liked", liked) }
    suspend fun ymLikedTracks(): List<String> = decodeCheckedWire(ask("ymLikedTracks"))
    suspend fun ymLikedLibrary(): YandexSearchResults = decodeCheckedWire(ask("ymLikedLibrary"))
    suspend fun ymNewReleases(): YandexSearchResults = decodeCheckedWire(ask("ymNewReleases"))
}
