package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YtmAccountSession
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.toFullTrack
import com.varuna.rustify.ui.AppPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** A ready-to-play, source-specific mix shown on the Home screen. */
data class HomeMix(
    val id: String,
    val source: String,
    val tracks: List<FullTrack>,
    /** "personal" or "new_releases". */
    val type: String = "personal"
)

/**
 * Builds mixes only from connected catalogues. Each source is isolated, so a failed provider cannot
 * hide the others; the combined rows round-robin tracks from every source that answered.
 */
object HomeMixesRepository {
    suspend fun load(
        platform: AppPlatform,
        spotify: SpotifyRepository,
        ytm: YtMusicRepository,
        yandex: YandexMusicRepository,
        spotifyConnected: Boolean,
        nowPlaying: FullTrack?,
        queue: List<FullTrack>
    ): List<HomeMix> = coroutineScope {
        val sources = buildList {
            if (spotifyConnected) add("spotify")
            if (YtmAccountSession.isConnected) add("ytm")
            if (YandexAccountSession.isConnected) add("yandex")
        }
        val jobs = sources.flatMap { source ->
            buildList {
                add(async { personalMix(platform, spotify, ytm, yandex, source, nowPlaying, queue) })
                when (source) {
                    "spotify" -> add(async { spotifyNewReleases(spotify) })
                    "ytm" -> add(async { ytmNewReleases(ytm) })
                    "yandex" -> add(async { yandexNewReleases(yandex) })
                }
            }
        }
        val loaded = jobs.awaitAll().filterNotNull()
        val personal = interleave(loaded.filter { it.type == "personal" })
        val releases = interleave(loaded.filter { it.type == "new_releases" })
        buildList {
            if (personal.isNotEmpty()) add(HomeMix("personal-all", "all", personal))
            if (releases.isNotEmpty()) add(HomeMix("new-all", "all", releases, "new_releases"))
            addAll(loaded)
        }
    }

    /** Round-robin tracks from each authorized provider, preserving source diversity. */
    private fun interleave(mixes: List<HomeMix>): List<FullTrack> {
        val queues = mixes.map { it.tracks.toMutableList() }.filter { it.isNotEmpty() }
        val seen = HashSet<String>()
        val result = mutableListOf<FullTrack>()
        var index = 0
        while (queues.any { it.isNotEmpty() }) {
            val queue = queues[index % queues.size]
            if (queue.isNotEmpty()) {
                val track = queue.removeAt(0)
                val id = track.id
                if (id == null || seen.add(id)) result += track
            }
            index++
        }
        return result
    }

    private suspend fun personalMix(
        platform: AppPlatform,
        spotify: SpotifyRepository,
        ytm: YtMusicRepository,
        yandex: YandexMusicRepository,
        source: String,
        nowPlaying: FullTrack?,
        queue: List<FullTrack>
    ): HomeMix? = withTimeoutOrNull(20_000L) {
        val result = attempt {
            val engine = DjEngine(
                platform = platform,
                repo = spotify,
                localProvider = { HeuristicDjProvider() },
                ytmRepo = ytm,
                yandexRepo = yandex,
                musicCatalog = source,
                providerOverride = HeuristicDjProvider()
            )
            engine.run(request = "discover new music", nowPlaying = nowPlaying, queue = queue, targetCount = 24)
        } ?: return@withTimeoutOrNull null
        val tracks = result.tracks.filter { it.id != null }.distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix("personal-$source", source, tracks)
    }

    /** Spotify's new-release shelf, expanded into playable tracks. */
    private suspend fun spotifyNewReleases(spotify: SpotifyRepository): HomeMix? = withTimeoutOrNull(12_000L) {
        val albums = attempt { spotify.getNewReleases(limit = 5).items } ?: return@withTimeoutOrNull null
        val tracks = coroutineScope {
            albums.map { album ->
                async { attempt { spotify.getAlbumTracks(album.id, limit = 8, offset = 0).items }.orEmpty() }
            }.awaitAll().flatten()
        }.distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix("new-spotify", "spotify", tracks, "new_releases")
    }

    /** Yandex's personalized new-releases landing shelf, expanded into playable tracks. */
    private suspend fun yandexNewReleases(yandex: YandexMusicRepository): HomeMix? = withTimeoutOrNull(25_000L) {
        val tracks = attempt { yandex.newReleases() }.orEmpty()
            .filter { it.available }
            .map { it.toFullTrack() }
            .distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix("new-yandex", "yandex", tracks, "new_releases")
    }

    /** YouTube Music's new-albums shelf, with a few tracks from each release. */
    private suspend fun ytmNewReleases(ytm: YtMusicRepository): HomeMix? = withTimeoutOrNull(12_000L) {
        if (attempt { ytm.ensureHome(emptyList()) } == null) return@withTimeoutOrNull null
        val albums = ytm.home?.shelves?.firstOrNull { it.id == "new_albums" }?.albums.orEmpty().take(4)
        val tracks = coroutineScope {
            albums.map { album ->
                async {
                    attempt { ytm.getAlbum(album.browseId)?.tracks.orEmpty().take(8).map { it.toFullTrack() } }
                        .orEmpty()
                }
            }.awaitAll().flatten()
        }.distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix("new-ytm", "ytm", tracks, "new_releases")
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
