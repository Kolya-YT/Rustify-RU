package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.ui.AppPlatform
import kotlinx.coroutines.CancellationException

/**
 * DJ engine. Orchestrates the full flow:
 *  1. Builds the [DjContext] (metrics + player state) via [DjContextBuilder].
 *  2. Picks the [DjProvider] according to [DjSettings.mode] and asks it for a [DjPlan].
 *  3. Resolves the plan's seeds to real tracks via [SpotifyRepository] (search for
 *     artists/tracks/queries + radio of the best seed), deduplicates, and spreads by artist for
 *     smooth transitions.
 *
 * Does not touch the player: it returns the result and the caller (DjScreen) enqueues with the
 * public `loadPlaylist` / `enqueueAll` methods.
 *
 * [localProvider] is the platform's "local" mode (`AppServices.localDjProvider`: Gemini Nano on
 * Android).
 */
internal fun normaliseDjSearchName(value: String): String =
    value.trim().lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() }

internal fun djTrackIdentity(track: FullTrack): String {
    val title = normaliseDjSearchName(track.name)
    val artist = normaliseDjSearchName(track.artists.firstOrNull()?.name.orEmpty())
    return "$title|$artist"
}

internal fun djArtistNameMatches(candidate: String, requested: String): Boolean {
    val left = normaliseDjSearchName(candidate)
    val right = normaliseDjSearchName(requested)
    return left.isNotBlank() && left == right
}

internal fun djTrackTitleMatches(title: String, requested: String): Boolean {
    val query = requested.substringAfterLast(" - ", requested).let(::normaliseDjSearchName)
    val candidate = normaliseDjSearchName(title)
    return query.isNotBlank() && candidate.isNotBlank() &&
        (candidate == query || candidate.contains(query))
}

class DjEngine(
    private val platform: AppPlatform,
    private val repo: SpotifyRepository,
    private val localProvider: () -> DjProvider,
    private val ytmRepo: YtMusicRepository? = null,
    private val yandexRepo: YandexMusicRepository? = null,
    private val musicCatalog: String = "spotify",
    /** Optional deterministic provider for background recommendation jobs; the screen keeps its configured provider. */
    private val providerOverride: DjProvider? = null
) {
    data class Result(val intro: String, val tracks: List<FullTrack>)

    /**
     * Generates a DJ session. An empty [request] ⇒ automix from the seed (now playing / top).
     */
    suspend fun run(
        request: String,
        nowPlaying: FullTrack?,
        queue: List<FullTrack>,
        targetCount: Int = 30
    ): Result {
        val djContext = DjContextBuilder.build(platform, nowPlaying, queue)
        val provider = providerFor()
        val plan = provider.plan(djContext, request)

        // If the provider already returned resolved tracks, keep them; otherwise resolve the seeds.
        val resolved = if (plan.tracks.isNotEmpty()) {
            plan.tracks
        } else {
            // Search the preferred catalogue first, then the remaining sources. A single provider
            // returning 429, timing out or having no matching result must not end the DJ session.
            val combined = LinkedHashMap<String, FullTrack>()
            for (catalog in djCatalogSearchOrder(musicCatalog)) {
                val tracks = when (catalog) {
                    "ytm" -> resolveYtmSeeds(plan.seeds, targetCount)
                    "yandex" -> resolveYandexSeeds(plan.seeds, targetCount)
                    else -> resolveSeeds(plan.seeds, nowPlaying, targetCount)
                }
                tracks.forEach { track ->
                    val id = track.id ?: return@forEach
                    if (combined.values.none { djTrackIdentity(it) == djTrackIdentity(track) }) {
                        if (id !in combined) combined[id] = track
                    }
                }
            }
            combined.values.toList()
        }

        val alreadyQueued = queue.mapNotNull { it.id }.toHashSet()
        val ordered = spreadByArtist(
            resolved.filter { it.id != null && it.id !in alreadyQueued }.distinctBy { it.id }
        ).take(targetCount)

        return Result(intro = plan.intro, tracks = ordered)
    }

    /**
     * YouTube Music catalogue path. It intentionally does not call Spotify radio or Spotify search:
     * all seeds are resolved against the selected catalogue, then converted to the shared player model.
     */
    private suspend fun resolveYtmSeeds(seeds: List<DjSeed>, targetCount: Int): List<FullTrack> {
        val catalog = ytmRepo ?: return emptyList()
        val found = LinkedHashMap<String, FullTrack>()
        for (seed in seeds) {
            if (found.size >= targetCount * 2) break
            val matches = runCatching { catalog.search(seed.value).tracks }.getOrDefault(emptyList())
            val relevant = when (seed.type) {
                DjSeed.Type.ARTIST -> matches.filter { track ->
                    track.artists.any { djArtistNameMatches(it.name, seed.value) }
                }
                DjSeed.Type.TRACK -> matches.filter { track -> djTrackTitleMatches(track.title, seed.value) }
                DjSeed.Type.MOOD -> matches
                DjSeed.Type.QUERY -> {
                    val artistTracks = matches.filter { track -> track.artists.any { djArtistNameMatches(it.name, seed.value) } }
                    if (artistTracks.isNotEmpty()) artistTracks else matches.filter { track ->
                        djTrackTitleMatches(track.title, seed.value) ||
                            track.artists.any { djArtistNameMatches(it.name, seed.value) }
                    }
                }
            }
            relevant.forEach { track ->
                val full = track.toFullTrack()
                full.id?.let { if (!found.containsKey(it)) found[it] = full }
            }
        }
        // When the user asks for an automatic mix without seeds, continue from their YTM favourites.
        if (found.isEmpty() && seeds.isEmpty()) {
            catalog.allFavorites.asReversed().forEach { track ->
                val full = track.toFullTrack()
                full.id?.let { id -> if (!found.containsKey(id)) found[id] = full }
            }
        }
        return found.values.toList()
    }

    private suspend fun resolveYandexSeeds(seeds: List<DjSeed>, targetCount: Int): List<FullTrack> {
        val catalog = yandexRepo ?: return emptyList()
        val found = LinkedHashMap<String, FullTrack>()

        // A failed search for one seed must not cancel the whole DJ session. This matters especially
        // for Yandex: its private catalogue API can rate-limit individual requests while the account
        // itself remains connected.
        for (seed in seeds) {
            if (found.size >= targetCount * 2) break
            val matches = try {
                catalog.search(seed.value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            val relevant = when (seed.type) {
                DjSeed.Type.ARTIST -> matches.filter { track ->
                    track.artists.any { djArtistNameMatches(it.name, seed.value) }
                }
                DjSeed.Type.TRACK -> matches.filter { track -> djTrackTitleMatches(track.title, seed.value) }
                DjSeed.Type.MOOD -> matches
                DjSeed.Type.QUERY -> {
                    val artistTracks = matches.filter { track -> track.artists.any { djArtistNameMatches(it.name, seed.value) } }
                    if (artistTracks.isNotEmpty()) artistTracks else matches.filter { track ->
                        djTrackTitleMatches(track.title, seed.value) ||
                            track.artists.any { djArtistNameMatches(it.name, seed.value) }
                    }
                }
            }
            relevant.forEach { track ->
                val full = track.toFullTrack()
                full.id?.let { id -> if (id !in found) found[id] = full }
            }
        }

        // A brand-new Yandex account has no listening history yet, so the heuristic may have no
        // seeds at all. In that case use the user's liked tracks as the starting point for automix.
        // Do not do this after a specific request: an empty mood/search result must stay empty rather
        // than unexpectedly playing unrelated favourites.
        if (found.isEmpty() && seeds.isEmpty()) {
            val liked = try {
                catalog.likedTracks()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            liked.asReversed().forEach { track ->
                val full = track.toFullTrack()
                full.id?.let { id -> if (id !in found) found[id] = full }
            }
        }
        return found.values.toList()
    }

    private fun providerFor(): DjProvider = providerOverride ?: when (DjSettings.mode(platform)) {
        DjMode.HEURISTIC -> HeuristicDjProvider()
        DjMode.LOCAL -> localProvider()
        DjMode.API -> ApiDjProvider(
            baseUrl = DjSettings.apiBaseUrl(platform),
            model = DjSettings.apiModel(platform),
            apiKey = DjSettings.apiKey(platform)
        )
    }

    /**
     * Resolves soft seeds to tracks. Strategy:
     *  - Each seed becomes tracks by searching or by resolving an artist → top tracks.
     *  - The best seed (the first resolved track) feeds [SpotifyRepository.getTrackRadio], which is
     *    the primary similarity signal (Spotify computes the affinity).
     *  - If the pool is short, it is expanded with the seed's related artists.
     */
    private suspend fun resolveSeeds(
        seeds: List<DjSeed>,
        nowPlaying: FullTrack?,
        targetCount: Int
    ): List<FullTrack> {
        val pool = LinkedHashMap<String, FullTrack>()
        fun add(tracks: List<FullTrack>) {
            tracks.forEach { t -> t.id?.let { id -> if (!pool.containsKey(id)) pool[id] = t } }
        }

        // The radio seed must come from the REQUEST's resolved seed, not from the currently-playing
        // track. Seeding from now-playing made every session re-seed off whatever was on (so asking
        // "energetic" while a chill track played kept returning chill). Fall back to now-playing only
        // if the request produced no usable seed (e.g. a blank automix request that resolved nothing).
        var radioSeedTrackId: String? = null
        var moodResolved = false

        for (seed in seeds) {
            if (pool.size >= targetCount * 2) break
            runCatching {
                when (seed.type) {
                    DjSeed.Type.ARTIST -> {
                        val artist = repo.searchArtists(seed.value, limit = 10).items
                            .firstOrNull { djArtistNameMatches(it.name, seed.value) }
                        if (artist != null) {
                            val top = repo.getArtistTopTracks(artist.id, limit = 10).items
                            add(top)
                            if (radioSeedTrackId == null) radioSeedTrackId = top.firstOrNull()?.id
                        }
                    }
                    DjSeed.Type.MOOD -> {
                        // A mood is what editorial playlists are for ("Chill Hits", "Lofi Beats").
                        // It used to be searched as a track *title*, so "chill" brought back songs
                        // literally called "Calming White Noise…" and then the radio of that — seen on
                        // the emulator in 4.4.
                        val found = DjMoodTracks.of(repo, seed.value)
                        add(found)
                        moodResolved = moodResolved || found.isNotEmpty()
                    }
                    DjSeed.Type.TRACK -> {
                        // That one song: the rest of the results are songs with a title like it.
                        val found = repo.searchTracks(seed.value, limit = 10).items
                            .filter { djTrackTitleMatches(it.name, seed.value) }
                        add(found)
                        if (radioSeedTrackId == null) radioSeedTrackId = found.firstOrNull()?.id
                    }
                    DjSeed.Type.QUERY -> {
                        // An artist by name, or else a mood or a genre in the person's own words; a
                        // title only when it is neither.
                        val artist = repo.searchArtists(seed.value, limit = 10).items
                            .firstOrNull { djArtistNameMatches(it.name, seed.value) }
                        // QUERY is a named artist or track phrase from the model, not a mood.
                        // Mood/genre requests arrive as MOOD seeds; do not silently substitute an
                        // unrelated editorial playlist when a requested artist was not found.
                        val found = if (artist != null) {
                            repo.getArtistTopTracks(artist.id, limit = 10).items
                        } else {
                            repo.searchTracks(seed.value, limit = 10).items
                                .filter { djTrackTitleMatches(it.name, seed.value) }
                        }
                        add(found)
                        if (radioSeedTrackId == null) radioSeedTrackId = found.firstOrNull()?.id
                    }
                }
            }
        }

        // Fall back to the now-playing track only if the request produced no usable seed — and never
        // after a mood: the radio of whatever happens to be playing is the opposite of "something chill"
        // half the time.
        if (radioSeedTrackId == null && !moodResolved) radioSeedTrackId = nowPlaying?.id

        // Primary signal: radio of the best seed (≈50 similar tracks).
        radioSeedTrackId?.let { id ->
            runCatching { add(repo.getTrackRadio(id)) }
        }

        // A new Spotify account may have no listening history yet. For an empty automix only,
        // use saved tracks as its seed instead of returning an empty queue.
        if (pool.isEmpty() && seeds.isEmpty()) {
            val liked = repo.likedTracks.toList().ifEmpty {
                runCatching { repo.getSavedTracks(limit = 50).items }.getOrDefault(emptyList())
            }
            add(liked)
        }

        // Reinforcement when there are few: related artists of the first artist seed.
        if (pool.size < targetCount) {
            val artistSeed = seeds.firstOrNull { it.type == DjSeed.Type.ARTIST }?.value
                ?: nowPlaying?.artists?.firstOrNull()?.name
            if (artistSeed != null) {
                runCatching {
                    val artist = repo.searchArtists(artistSeed, limit = 1).items.firstOrNull()
                    if (artist != null) {
                        val related = repo.getRelatedArtists(artist.id, limit = 5).items
                        related.forEach { ra ->
                            if (pool.size >= targetCount * 2) return@forEach
                            runCatching { add(repo.getArtistTopTracks(ra.id, limit = 5).items) }
                        }
                    }
                }
            }
        }

        return pool.values.toList()
    }

    /**
     * Avoids two consecutive songs from the same artist (smooth transition). Distributes round-robin
     * by primary artist; deterministic given the same input (no randomness).
     */
    private fun spreadByArtist(tracks: List<FullTrack>): List<FullTrack> {
        if (tracks.size <= 2) return tracks
        val byArtist = LinkedHashMap<String, ArrayDeque<FullTrack>>()
        tracks.forEach { t ->
            val key = t.artists.firstOrNull()?.id?.ifBlank { null }
                ?: t.artists.firstOrNull()?.name?.lowercase()
                ?: "?"
            byArtist.getOrPut(key) { ArrayDeque() }.add(t)
        }
        val result = ArrayList<FullTrack>(tracks.size)
        var lastKey: String? = null
        while (result.size < tracks.size) {
            var progressed = false
            for ((key, deque) in byArtist) {
                if (deque.isEmpty()) continue
                if (key == lastKey && byArtist.count { it.value.isNotEmpty() } > 1) continue
                result.add(deque.removeFirst())
                lastKey = key
                progressed = true
            }
            // Safeguard: if everything remaining is from the same artist, drain it to avoid an infinite loop.
            if (!progressed) {
                byArtist.values.forEach { d -> while (d.isNotEmpty()) result.add(d.removeFirst()) }
            }
        }
        return result
    }
}
