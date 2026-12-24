package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YtmAccountSession
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.toFullTrack
import com.varuna.rustify.ui.AppPlatform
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
 * Builds lightweight personal mixes from the same listening context as DJ.
 *
 * The home page must not invoke a configured remote AI provider just to render recommendations:
 * use the offline heuristic and let the catalogue do the matching. Each catalogue is isolated,
 * so a disconnected or temporarily unavailable service cannot hide the others.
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
                if (source == "spotify") add(async { spotifyNewReleases(spotify) })
                if (source == "ytm") add(async { ytmNewReleases(ytm) })
                if (source == "yandex") add(async { yandexNewReleases(yandex) })
            }
        }
        val loaded = jobs.awaitAll().filterNotNull()
        val personal = loaded.filter { it.type == "personal" }
        val releases = loaded.filter { it.type == "new_releases" }
        buildList {
            val mixedPersonal = interleave(personal)
            if (mixedPersonal.isNotEmpty()) add(HomeMix("personal-all", "all", mixedPersonal))
            val mixedReleases = interleave(releases)
            if (mixedReleases.isNotEmpty()) add(HomeMix("new-all", "all", mixedReleases, "new_releases"))
            addAll(loaded)
        }
    }

    /** Round-robin tracks from each authorized provider so the combined mix really alternates sources. */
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
        runCatching {
        val engine = DjEngine(
            platform = platform,
            repo = spotify,
            localProvider = { HeuristicDjProvider() },
            ytmRepo = ytm,
            yandexRepo = yandex,
            musicCatalog = source,
            providerOverride = HeuristicDjProvider()
        )
        val result = engine.run(request = "discover new music", nowPlaying = nowPlaying, queue = queue, targetCount = 24)
        val tracks = result.tracks.filter { it.id != null }.distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix(id = "personal-$source", source = source, tracks = tracks)
        }.getOrNull()
    }

    /** Recent Spotify releases, expanded to a short playable preview rather than album-only tiles. */
    private suspend fun spotifyNewReleases(spotify: SpotifyRepository): HomeMix? = withTimeoutOrNull(12_000L) {
        runCatching {
        val albums = spotify.getNewReleases(limit = 5).items
        val tracks = coroutineScope {
            albums.map { album ->
                async { runCatching { spotify.getAlbumTracks(album.id, limit = 8, offset = 0).items }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }.distinctBy { it.id }
        if (tracks.isEmpty()) null else HomeMix("new-spotify", "spotify", tracks, "new_releases")
        }.getOrNull()
    }


    /** Yandex's personalized new-releases landing shelf, expanded into playable tracks. */
    private suspend fun yandexNewReleases(yandex: YandexMusicRepository): HomeMix? = withTimeoutOrNull(25_000L) {
        runCatching {
            val tracks = yandex.newReleases().filter { it.available }.map { it.toFullTrack() }.distinctBy { it.id }
            if (tracks.isEmpty()) null else HomeMix("new-yandex", "yandex", tracks, "new_releases")
        }.getOrNull()
    }

    /** YouTube Music's own new-albums shelf, with a few tracks from each release. */
    private suspend fun ytmNewReleases(ytm: YtMusicRepository): HomeMix? = withTimeoutOrNull(12_000L) {
        runCatching {
            ytm.ensureHome(emptyList())
            val albums = ytm.home?.shelves?.firstOrNull { it.id == "new_albums" }?.albums.orEmpty().take(4)
            val tracks = coroutineScope {
                albums.map { album ->
                    async { runCatching { ytm.getAlbum(album.browseId)?.tracks.orEmpty().take(8).map { it.toFullTrack() } }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }.distinctBy { it.id }
            if (tracks.isEmpty()) null else HomeMix("new-ytm", "ytm", tracks, "new_releases")
        }.getOrNull()
    }

}
