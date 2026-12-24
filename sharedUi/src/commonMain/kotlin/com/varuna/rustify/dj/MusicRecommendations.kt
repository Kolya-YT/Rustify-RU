package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SimpleArtist
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.TrackRef
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.metrics.ListeningTracker
import com.varuna.rustify.metrics.PlayEvent
import com.varuna.rustify.metrics.PlayStats
import com.varuna.rustify.platform.currentTimeMillis
import com.varuna.rustify.platform.IO
import kotlinx.coroutines.Dispatchers
import com.varuna.rustify.ui.AppFile
import com.varuna.rustify.ui.AppPlatform
import com.varuna.rustify.ui.child
import com.varuna.rustify.ui.readTextOrNull
import com.varuna.rustify.ui.writeTextAtomically
import com.varuna.rustify.util.defaultLanguageTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * One contract for every catalogue. YTM is available anonymously; Spotify and Yandex require
 * connected accounts. A provider failure is deliberately local to that provider/call.
 */
interface MusicRecommendationProvider {
    val id: String
    suspend fun isAvailable(): Boolean
    suspend fun liked(): List<FullTrack>
    suspend fun similar(track: FullTrack): List<FullTrack>
    suspend fun discover(language: String): List<FullTrack>
    suspend fun newReleases(): List<FullTrack> = emptyList()
}

private suspend fun <T> safely(timeoutMs: Long, block: suspend () -> T): T? =
    withTimeoutOrNull(timeoutMs) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

private fun languageQuery(language: String): String = when (language.substringBefore('-').lowercase()) {
    "ru" -> "русская музыка новые исполнители"
    "es" -> "música nueva en español"
    "ja" -> "日本の新しい音楽"
    "ko" -> "한국 최신 음악"
    "zh" -> "华语新音乐"
    "fr" -> "nouvelle musique française"
    "de" -> "neue deutsche musik"
    "pt" -> "música nova em português"
    else -> "new alternative indie music"
}

private fun trackQuery(track: FullTrack): String =
    listOf(track.artists.firstOrNull()?.name.orEmpty(), track.name)
        .filter { it.isNotBlank() }.joinToString(" ").ifBlank { track.name }

/** Spotify's own inspiredby-mix radio, never a search for a playlist named "Track Radio". */
class SpotifyRecommendationProvider(
    private val repository: SpotifyRepository,
    private val connected: () -> Boolean
) : MusicRecommendationProvider {
    override val id = "spotify"

    override suspend fun isAvailable() = connected()

    override suspend fun liked(): List<FullTrack> = repository.getAllLikedTracks()

    override suspend fun similar(track: FullTrack): List<FullTrack> {
        val spotifyId = (TrackRef.parse(track.id) as? TrackRef.Spotify)?.id
            ?: repository.searchTracks(trackQuery(track), limit = 2).items.firstOrNull()?.id
        return spotifyId?.let { repository.getTrackRadio(it) }.orEmpty()
    }

    override suspend fun discover(language: String): List<FullTrack> =
        repository.searchTracks(languageQuery(language), limit = 30).items

    override suspend fun newReleases(): List<FullTrack> {
        val albums = repository.getNewReleases(limit = 6).items
        return coroutineScope {
            albums.map { album ->
                async { repository.getAlbumTracks(album.id, limit = 8, offset = 0).items }
            }.map { it.await() }.flatten()
        }
    }
}

/** Public charts and per-track radio work even when no Google account is connected. */
class YouTubeMusicRecommendationProvider(
    private val repository: YtMusicRepository
) : MusicRecommendationProvider {
    override val id = "ytm"

    override suspend fun isAvailable() = true

    override suspend fun liked(): List<FullTrack> = repository.allFavorites.map { it.toFullTrack() }

    override suspend fun similar(track: FullTrack): List<FullTrack> {
        val direct = (TrackRef.parse(track.id) as? TrackRef.Ytm)?.videoId
        val resolved = if (direct != null) emptyList() else
            repository.search(trackQuery(track)).tracks.take(2)
        val seedIds = listOfNotNull(direct) + resolved.map { it.videoId }
        val radio = repository.radio(seedIds)
        return if (radio.isNotEmpty()) radio.map { it.toFullTrack() }
        else resolved.map { it.toFullTrack() }
    }

    override suspend fun discover(language: String): List<FullTrack> {
        repository.ensureHome(emptyList())
        val homeTracks = repository.home?.shelves.orEmpty()
            .filter { it.id in setOf("quick_picks", "top_songs", "trending", "new_videos") }
            .flatMap { it.tracks }
            .map { it.toFullTrack() }
        val searched = repository.search(languageQuery(language)).tracks.map { it.toFullTrack() }
        return homeTracks + searched
    }

    override suspend fun newReleases(): List<FullTrack> {
        repository.ensureHome(emptyList())
        val albums = repository.home?.shelves?.firstOrNull { it.id == "new_albums" }?.albums.orEmpty().take(6)
        return coroutineScope {
            albums.map { album ->
                async { repository.getAlbum(album.browseId)?.tracks.orEmpty().take(8).map { it.toFullTrack() } }
            }.map { it.await() }.flatten()
        }
    }
}

/** Yandex's verified /tracks/{id}/similar response, routed through the existing Env-based core. */
class YandexRecommendationProvider(
    private val repository: YandexMusicRepository,
    private val connected: () -> Boolean
) : MusicRecommendationProvider {
    override val id = "yandex"

    override suspend fun isAvailable() = connected()

    override suspend fun liked(): List<FullTrack> = repository.likedTracks().map { it.toFullTrack() }

    override suspend fun similar(track: FullTrack): List<FullTrack> {
        val direct = (TrackRef.parse(track.id) as? TrackRef.Yandex)?.trackId
        val seedId = direct ?: repository.search(trackQuery(track)).firstOrNull()?.id
        return seedId?.let { repository.similar(it).map { item -> item.toFullTrack() } }.orEmpty()
    }

    override suspend fun discover(language: String): List<FullTrack> =
        repository.search(languageQuery(language)).map { it.toFullTrack() }

    override suspend fun newReleases(): List<FullTrack> =
        repository.newReleases().filter { it.available }.map { it.toFullTrack() }
}

data class RecommendationSnapshot(
    val tracks: List<FullTrack> = emptyList(),
    val mixes: List<HomeMix> = emptyList(),
    val hasMore: Boolean = false,
    val loading: Boolean = false
)

/** Public YouTube Music discovery remains available without an account; private libraries do not. */
object RecommendationProviderMatrix {
    data class ProviderAccess(val id: String, val publicCatalogue: Boolean, val accountConnected: Boolean) {
        val available: Boolean get() = publicCatalogue || accountConnected
    }

    fun forAccounts(spotify: Boolean, ytmAccount: Boolean, yandex: Boolean): List<ProviderAccess> = listOf(
        ProviderAccess("spotify", publicCatalogue = false, accountConnected = spotify),
        ProviderAccess("ytm", publicCatalogue = true, accountConnected = ytmAccount),
        ProviderAccess("yandex", publicCatalogue = false, accountConnected = yandex)
    )

    fun activeIds(spotify: Boolean, ytmAccount: Boolean, yandex: Boolean): List<String> =
        forAccounts(spotify, ytmAccount, yandex).filter { it.available }.map { it.id }
}

data class RecommendationCandidate(
    val track: FullTrack,
    val fromFamiliarRadio: Boolean
)

@Serializable
private data class RecommendationCache(
    val savedAt: Long = 0,
    val tracks: List<FullTrack> = emptyList(),
    val recentlyShown: List<String> = emptyList()
)

/**
 * Coordinates independent provider calls and emits a new snapshot whenever one returns. It keeps
 * the visible prefix stable; new batches only append, and the next page expands fresh radio seeds.
 */
class HomeRecommendationEngine(
    private val platform: AppPlatform,
    spotify: SpotifyRepository,
    ytm: YtMusicRepository,
    yandex: YandexMusicRepository,
    private val spotifyConnected: () -> Boolean,
    private val nowPlaying: () -> FullTrack?,
    private val queue: () -> List<FullTrack>
) {
    private val providers: List<MusicRecommendationProvider> = listOf(
        SpotifyRecommendationProvider(spotify, spotifyConnected),
        YouTubeMusicRecommendationProvider(ytm),
        YandexRecommendationProvider(yandex) { YandexAccountSession.isConnected }
    )
    private val mutex = Mutex()
    private val cacheMutex = Mutex()
    private val candidates = linkedMapOf<String, RecommendationCandidate>()
    private val liked = linkedMapOf<String, FullTrack>()
    private val releases = linkedMapOf<String, FullTrack>()
    private val visible = mutableListOf<FullTrack>()
    private val recentlyShown = linkedSetOf<String>()
    private val expandedSeeds = mutableSetOf<String>()
    private val availableProviders = mutableListOf<MusicRecommendationProvider>()
    private val cacheFile: AppFile = platform.filesDir.child("home_recommendation_feed.json")

    private var stats = PlayStats()
    private var languages = listOf(defaultLanguageTag())
    private var skippedIds = emptySet<String>()
    private var targetVisible = PAGE_SIZE
    private var initialized = false
    private var loading = false

    suspend fun loadInitial(onUpdate: suspend (RecommendationSnapshot) -> Unit): RecommendationSnapshot {
        mutex.withLock {
            candidates.clear()
            liked.clear()
            releases.clear()
            visible.clear()
            recentlyShown.clear()
            expandedSeeds.clear()
            availableProviders.clear()
            targetVisible = PAGE_SIZE
            initialized = false
            loading = true
        }
        loadCache()
        onUpdate(snapshot())
        val now = currentTimeMillis()
        stats = safely(HISTORY_TIMEOUT_MS) {
            ListeningTracker.stats(platform, 0L, now + 1L)
        } ?: PlayStats()
        skippedIds = stats.recent.asSequence()
            .filter { !it.counted || (it.durationMs > 0 && it.listenedMs < it.durationMs / 4) }
            .flatMap { event -> sequenceOf(event.trackId, RecommendationRanker.canonicalKey(historyTrack(event))) }
            .filter { it.isNotBlank() }.toSet()
        languages = languagePreferences(stats)
        val seeds = initialSeeds(stats, nowPlaying(), queue()).take(MAX_SEEDS)
        runProviders(seeds, languages, onUpdate)
        val final = mutex.withLock {
            initialized = true
            loading = false
            fillVisibleLocked()
            snapshotLocked()
        }
        persistCache()
        onUpdate(final)
        return final
    }

    suspend fun loadNext(onUpdate: suspend (RecommendationSnapshot) -> Unit): RecommendationSnapshot {
        if (!initialized) return loadInitial(onUpdate)
        val seeds = mutex.withLock {
            if (loading) return snapshotLocked()
            loading = true
            targetVisible += PAGE_SIZE
            fillVisibleLocked()
            candidates.values.asSequence()
                .map { it.track }
                 .filter { track -> availableProviders.any { "${it.id}|${RecommendationRanker.canonicalKey(track)}" !in expandedSeeds } }
                .distinctBy(RecommendationRanker::canonicalKey)
                .take(MAX_SEEDS)
                .toList()
        }
        onUpdate(snapshot())
        val active = mutex.withLock { availableProviders.toList() }
        coroutineScope {
            active.forEach { provider ->
                launch {
                    seeds.forEach { seed ->
                        launch {
                            val key = "${provider.id}|${RecommendationRanker.canonicalKey(seed)}"
                            val shouldExpand = mutex.withLock { expandedSeeds.add(key) }
                            if (!shouldExpand) return@launch
                            val tracks = safely(PROVIDER_TIMEOUT_MS) { provider.similar(seed) }.orEmpty()
                            accept(tracks, fromFamiliarRadio = isFamiliarSeed(seed), onUpdate = onUpdate)
                        }
                    }
                }
            }
        }
        val final = mutex.withLock {
            loading = false
            fillVisibleLocked()
            snapshotLocked()
        }
        persistCache()
        onUpdate(final)
        return final
    }

    private suspend fun runProviders(
        seeds: List<FullTrack>,
        languages: List<String>,
        onUpdate: suspend (RecommendationSnapshot) -> Unit
    ) = coroutineScope {
        providers.forEach { provider ->
            launch {
                val available = safely(AVAILABILITY_TIMEOUT_MS) { provider.isAvailable() } == true
                if (!available) return@launch
                mutex.withLock { if (availableProviders.none { it.id == provider.id }) availableProviders.add(provider) }

                val favorites = safely(PROVIDER_TIMEOUT_MS) { provider.liked() }.orEmpty()
                if (favorites.isNotEmpty()) {
                    mutex.withLock { favorites.forEach { track ->
                        val key = RecommendationRanker.canonicalKey(track)
                        if (key !in liked) liked[key] = track
                    } }
                    accept(favorites, fromFamiliarRadio = true, onUpdate = onUpdate)
                }

                val fresh = safely(PROVIDER_TIMEOUT_MS) { provider.newReleases() }.orEmpty()
                if (fresh.isNotEmpty()) {
                    mutex.withLock { fresh.forEach { track ->
                        val key = RecommendationRanker.canonicalKey(track)
                        if (key !in releases) releases[key] = track
                    } }
                    accept(fresh, fromFamiliarRadio = false, onUpdate = onUpdate)
                }

                val discoverySeeds = mutableListOf<FullTrack>()
                for (language in languages.take(2)) {
                    val discovered = safely(PROVIDER_TIMEOUT_MS) { provider.discover(language) }.orEmpty()
                    if (discovered.isNotEmpty()) {
                        discoverySeeds += discovered.take(5)
                        accept(discovered, fromFamiliarRadio = false, onUpdate = onUpdate)
                    }
                }

                val providerSeeds = (seeds + favorites.take(5) + discoverySeeds)
                    .distinctBy(RecommendationRanker::canonicalKey).take(MAX_SEEDS)
                for (seed in providerSeeds) {
                    val key = "${provider.id}|${RecommendationRanker.canonicalKey(seed)}"
                    val shouldExpand = mutex.withLock { expandedSeeds.add(key) }
                    if (!shouldExpand) continue
                    launch {
                        val related = safely(PROVIDER_TIMEOUT_MS) { provider.similar(seed) }.orEmpty()
                        accept(related, fromFamiliarRadio = isFamiliarSeed(seed), onUpdate = onUpdate)
                    }
                }
            }
        }
    }

    private suspend fun accept(
        tracks: List<FullTrack>,
        fromFamiliarRadio: Boolean,
        onUpdate: suspend (RecommendationSnapshot) -> Unit
    ) {
        if (tracks.isEmpty()) return
        val updated = mutex.withLock {
            tracks.forEach { track ->
                if (track.name.isBlank()) return@forEach
                val key = RecommendationRanker.canonicalKey(track)
                val old = candidates[key]
                candidates[key] = if (old == null) RecommendationCandidate(track, fromFamiliarRadio)
                else old.copy(fromFamiliarRadio = old.fromFamiliarRadio || fromFamiliarRadio)
            }
            fillVisibleLocked()
            snapshotLocked()
        }
        onUpdate(updated)
        persistCache()
    }

    private fun fillVisibleLocked() {
        val ranked = RecommendationRanker.rank(
            candidates.values.toList(), stats, recentlyShown, skippedIds, targetVisible + PAGE_SIZE
        )
        val alreadyVisible = visible.mapTo(HashSet(), RecommendationRanker::canonicalKey)
        ranked.forEach { track ->
            if (visible.size >= targetVisible) return
            val key = RecommendationRanker.canonicalKey(track)
            if (alreadyVisible.add(key)) {
                visible += track
                recentlyShown += key
            }
        }
    }

    private fun snapshotLocked(): RecommendationSnapshot {
        val ranked = RecommendationRanker.rank(candidates.values.toList(), stats, recentlyShown, skippedIds, 120)
        val discoveries = ranked.filterNot { RecommendationRanker.isFamiliar(it, candidates, stats) }.take(24)
        val mixes = buildList {
            if (ranked.isNotEmpty()) add(HomeMix("my-mix", "all", ranked.take(24), "my_mix"))
            if (discoveries.isNotEmpty()) add(HomeMix("discoveries", "all", discoveries, "discoveries"))
            if (liked.isNotEmpty()) add(HomeMix("favorites", "all", liked.values.take(24), "favorites"))
            if (releases.isNotEmpty()) add(HomeMix("new-releases", "all", releases.values.take(24), "new_releases"))
        }
        val hasUnexpanded = candidates.values.any { candidate ->
            availableProviders.any { "${it.id}|${RecommendationRanker.canonicalKey(candidate.track)}" !in expandedSeeds }
        }
        val visibleKeys = visible.mapTo(HashSet(), RecommendationRanker::canonicalKey)
        val hasUnshown = candidates.keys.any { it !in visibleKeys }
        val hasMore = hasUnshown || hasUnexpanded
        return RecommendationSnapshot(visible.toList(), mixes, hasMore, loading)
    }

    private suspend fun snapshot(): RecommendationSnapshot = mutex.withLock { snapshotLocked() }

    private suspend fun loadCache() = withContext(Dispatchers.IO) {
        val raw = runCatching { cacheFile.readTextOrNull() }.getOrNull() ?: return@withContext
        val cache = runCatching {
            com.varuna.rustify.bridge.RustifyJson.decodeFromString(RecommendationCache.serializer(), raw)
        }.getOrNull() ?: return@withContext
        if (currentTimeMillis() - cache.savedAt > CACHE_TTL_MS) return@withContext
        mutex.withLock {
            visible.clear()
            visible.addAll(cache.tracks.take(PAGE_SIZE))
            recentlyShown.addAll(cache.recentlyShown.takeLast(MAX_RECENTLY_SHOWN))
            recentlyShown.addAll(cache.tracks.map(RecommendationRanker::canonicalKey))
        }
    }

    private suspend fun persistCache() = withContext(Dispatchers.IO) {
        cacheMutex.withLock {
            val cache = mutex.withLock {
                RecommendationCache(
                    savedAt = currentTimeMillis(),
                    tracks = visible.toList(),
                    recentlyShown = recentlyShown.toList().takeLast(MAX_RECENTLY_SHOWN)
                )
            }
            runCatching {
                cacheFile.writeTextAtomically(
                    com.varuna.rustify.bridge.RustifyJson.encodeToString(RecommendationCache.serializer(), cache)
                )
            }
        }
    }

    private fun initialSeeds(
        history: PlayStats,
        current: FullTrack?,
        queued: List<FullTrack>
    ): List<FullTrack> {
        val fromHistory = history.recent.take(12).map(::historyTrack)
        val fromTop = history.topTracks.take(8).map { row ->
            FullTrack(
                id = row.key.takeIf { key -> (key.length == 22 && key.all { it.isLetterOrDigit() }) || key.startsWith("ytm:") || key.startsWith("ym:") },
                name = row.name,
                artists = row.subtitle.split(',').map { SimpleArtist(name = it.trim()) }.filter { it.name.isNotBlank() }
            )
        }
        return (listOfNotNull(current) + queued.take(3) + fromHistory + fromTop)
            .filter { it.name.isNotBlank() }
            .distinctBy(RecommendationRanker::canonicalKey)
            .take(MAX_SEEDS)
    }

    private fun historyTrack(event: PlayEvent) = FullTrack(
        id = event.trackId.takeIf { TrackRef.parse(it) != null },
        name = event.trackName,
        artists = event.artistNames.map { SimpleArtist(name = it) },
        isrc = event.isrc
    )

    private fun isFamiliarSeed(track: FullTrack): Boolean {
        val key = RecommendationRanker.canonicalKey(track)
        return stats.recent.any { RecommendationRanker.canonicalKey(historyTrack(it)) == key } ||
            liked.containsKey(key) ||
            track.artists.any { artist -> stats.topArtists.any { it.name.equals(artist.name, true) } }
    }

    private fun languagePreferences(history: PlayStats): List<String> {
        val app = defaultLanguageTag().substringBefore('-').lowercase()
        val listened = history.recent
            .mapNotNull { detectLanguage(it.trackName + " " + it.artistNames.joinToString(" ")) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return (listOf(app) + listened).distinct().take(3)
    }

    private fun detectLanguage(text: String): String? {
        if (text.any { it in '\u3040'..'\u30ff' }) return "ja"
        if (text.any { it in '\uac00'..'\ud7af' }) return "ko"
        if (text.any { it in '\u4e00'..'\u9fff' }) return "zh"
        if (text.any { it in '\u0400'..'\u04ff' }) return "ru"
        val lower = " ${text.lowercase()} "
        if (listOf(" el ", " la ", " los ", " las ", " que ", " corazón ", " canción ").any { it in lower }) return "es"
        if (listOf(" the ", " and ", " you ", " with ", " love ", " night ").any { it in lower }) return "en"
        if (listOf(" le ", " les ", " une ", " des ", " amour ").any { it in lower }) return "fr"
        return null
    }

    companion object {
        const val PAGE_SIZE = 40
        const val MAX_SEEDS = 8
        private const val PROVIDER_TIMEOUT_MS = 14_000L
        private const val AVAILABILITY_TIMEOUT_MS = 3_000L
        private const val HISTORY_TIMEOUT_MS = 8_000L
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private const val MAX_RECENTLY_SHOWN = 500
    }
}

object RecommendationRanker {
    fun canonicalKey(track: FullTrack): String {
        val isrc = track.isrc.trim().uppercase()
        if (isrc.isNotBlank()) return "isrc:$isrc"
        val title = fold(track.name)
        val artists = track.artists.map { fold(it.name) }.filter { it.isNotBlank() }.sorted().joinToString("|")
        return "meta:$title|$artists"
    }

    fun rank(
        candidates: List<RecommendationCandidate>,
        history: PlayStats,
        recentlyShown: Set<String>,
        skippedIds: Set<String>,
        limit: Int
    ): List<FullTrack> {
        if (limit <= 0) return emptyList()
        val historyIds = history.recent.mapNotNull { it.trackId.takeIf(String::isNotBlank) }.toSet()
        val historyKeys = history.recent.map { event ->
            canonicalKey(FullTrack(id = event.trackId.takeIf(String::isNotBlank), name = event.trackName,
                artists = event.artistNames.map { SimpleArtist(name = it) }, isrc = event.isrc))
        }.toSet()
        val familiarArtists = (history.topArtists.map { it.name } + history.recent.flatMap { it.artistNames })
            .map(::fold).filter { it.isNotBlank() }.toSet()
        val unique = linkedMapOf<String, RecommendationCandidate>()
        candidates.forEach { candidate ->
            val key = canonicalKey(candidate.track)
            val previous = unique[key]
            unique[key] = if (previous == null) candidate
            else previous.copy(fromFamiliarRadio = previous.fromFamiliarRadio || candidate.fromFamiliarRadio)
        }
        data class Scored(val candidate: RecommendationCandidate, val familiar: Boolean, val score: Double, val artists: List<String>)
        val scored = unique.values.map { candidate ->
            val track = candidate.track
            val key = RecommendationRanker.canonicalKey(track)
            val artists = track.artists.map { fold(it.name) }.filter { it.isNotBlank() }.distinct()
            val familiar = candidate.fromFamiliarRadio || key in historyKeys ||
                (track.id?.let { it in historyIds } == true) || track.artists.any { fold(it.name) in familiarArtists }
            val skipped = key in skippedIds || (track.id?.let { it in skippedIds } == true)
            val recent = key in recentlyShown || key in historyKeys || (track.id?.let { it in historyIds } == true)
            val score = (if (familiar) 10.0 else 6.0) -
                (if (skipped) 4.0 else 0.0) -
                (if (recent) 1.8 else 0.0) +
                (if (track.isrc.isNotBlank()) 0.25 else 0.0)
            Scored(candidate, familiar, score, artists)
        }.map { ScoredCandidate(it.candidate, it.familiar, it.score, it.artists) }.sortedByDescending { it.score }
        val familiar = scored.filter { it.familiar }.toMutableList()
        val novel = scored.filterNot { it.familiar }.toMutableList()
        val result = mutableListOf<FullTrack>()
        val used = HashSet<String>()
        val artistCounts = HashMap<String, Int>()
        for (index in 0 until limit) {
            if (index % 40 == 0) artistCounts.clear()
            val preferFamiliar = index % 40 < 28
            val preferred = if (preferFamiliar) familiar else novel
            val fallback = if (preferFamiliar) novel else familiar
            val picked = takeEligible(preferred, artistCounts, used)
                ?: takeEligible(fallback, artistCounts, used)
                ?: break
            result += picked.candidate.track
            used += canonicalKey(picked.candidate.track)
            picked.artists.forEach { artist -> artistCounts[artist] = (artistCounts[artist] ?: 0) + 1 }
        }
        return result
    }

    fun isFamiliar(
        track: FullTrack,
        candidates: Map<String, RecommendationCandidate>,
        history: PlayStats
    ): Boolean {
        val candidate = candidates[canonicalKey(track)] ?: return false
        val historyArtists = (history.topArtists.map { it.name } + history.recent.flatMap { it.artistNames }).map(::fold)
        val historyIds = history.recent.map { it.trackId }.toSet()
        val historyKeys = history.recent.map { event ->
            canonicalKey(FullTrack(id = event.trackId, name = event.trackName,
                artists = event.artistNames.map { SimpleArtist(name = it) }, isrc = event.isrc))
        }.toSet()
        return candidate.fromFamiliarRadio || canonicalKey(track) in historyKeys ||
            track.id?.let { it in historyIds } == true || track.artists.any { fold(it.name) in historyArtists }
    }

    private fun takeEligible(
        pool: MutableList<ScoredCandidate>,
        artistCounts: MutableMap<String, Int>,
        used: Set<String>
    ): ScoredCandidate? {
        val index = pool.indexOfFirst { candidate ->
            canonicalKey(candidate.candidate.track) !in used &&
                candidate.artists.all { (artistCounts[it] ?: 0) < 2 }
        }
        return if (index >= 0) pool.removeAt(index) else null
    }

    private data class ScoredCandidate(
        val candidate: RecommendationCandidate,
        val familiar: Boolean,
        val score: Double,
        val artists: List<String>
    )

    private fun fold(value: String): String = value.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]"), "")
        .trim()
}
