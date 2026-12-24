package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.ui.AppPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A ready-to-play, source-specific mix shown on the Home screen. */
data class HomeMix(
    val id: String,
    val source: String,
    val title: String,
    val description: String,
    val tracks: List<FullTrack>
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
            add("ytm")
            if (YandexAccountSession.isConnected) add("yandex")
        }
        sources.map { source ->
            async {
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
                    val result = engine.run(
                        request = "",
                        nowPlaying = nowPlaying,
                        queue = queue,
                        targetCount = 24
                    )
                    val tracks = result.tracks.filter { it.id != null }.distinctBy { it.id }
                    if (tracks.isEmpty()) null else HomeMix(
                        id = "personal-$source",
                        source = source,
                        title = "Твой микс",
                        description = when (source) {
                            "spotify" -> "На основе последних прослушиваний · Spotify"
                            "ytm" -> "На основе последних прослушиваний · YouTube Music"
                            else -> "На основе последних прослушиваний · Яндекс Музыка"
                        },
                        tracks = tracks
                    )
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }
}
