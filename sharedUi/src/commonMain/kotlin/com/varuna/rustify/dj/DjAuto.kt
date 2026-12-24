package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.player.PlayerController
import com.varuna.rustify.ui.AppPlatform
import com.varuna.rustify.ui.appString
import com.varuna.rustify.ui.resources.Res
import com.varuna.rustify.ui.resources.dj_mood_chill
import com.varuna.rustify.ui.resources.dj_mood_energetic
import com.varuna.rustify.ui.resources.dj_mood_focus
import com.varuna.rustify.ui.resources.dj_mood_happy
import com.varuna.rustify.ui.resources.dj_mood_melancholic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * A mood of the autonomous DJ: a vibe with its search query (in English, which matches best on
 * Spotify) and its i18n labels.
 */
/**
 * Search language is catalog-aware: Spotify's editorial playlists use canonical English names,
 * while YTM and Yandex should receive the user's Russian query.
 */
internal fun djCatalogMoodQuery(language: String, catalog: String, englishQuery: String, russianQuery: String): String =
    if (language.startsWith("ru") && catalog != "spotify") russianQuery else englishQuery

/** Selected catalogue first, then the remaining connected catalogues as independent fallbacks. */
internal fun djCatalogSearchOrder(preferred: String): List<String> =
    (listOf(preferred, "spotify", "ytm", "yandex")).distinct()

data class DjMood(
    val id: String,
    /** What its playlists are searched by ([DjMoodTracks]): a playlist's name, not a pile of keywords. */
    val query: String,
    val labelRes: StringResource,
    /** Localized catalog query; English is not forced on users with a Russian interface. */
    val russianQuery: String = query
) {
    /** In the interface's language. */
    suspend fun label(): String = appString(labelRes)
}

object DjMoods {
    val MOODS: List<DjMood> = listOf(
        DjMood("chill", "chill", Res.string.dj_mood_chill, "спокойная музыка"),
        DjMood("energetic", "energy boost", Res.string.dj_mood_energetic, "энергичная музыка"),
        DjMood("happy", "happy hits", Res.string.dj_mood_happy, "весёлая позитивная музыка"),
        DjMood("focus", "focus", Res.string.dj_mood_focus, "музыка для концентрации"),
        DjMood("melancholic", "melancholy", Res.string.dj_mood_melancholic, "меланхоличная музыка"),
    )
}

/**
 * Autonomous DJ. You just press the button: the DJ announces a mood (with voice), queues a block of
 * ~5 songs for that mood (favorites and/or suggestions per [DjSettings.autoSource]), and on "next"
 * (button or the DJ icon on the Track screen) it changes mood.
 *
 * Singleton: keeps the session alive so the player icon can advance without re-creating anything.
 * Enqueues through the [PlayerController] it is started with, and speaks through the platform's
 * [DjVoiceOutput].
 *
 * Robustness:
 *  - Immediate feedback: `State.preparing` is set as soon as you press, so the UI shows a spinner and
 *    you cannot press again (which would otherwise cause a double voice and double enqueue).
 *  - Single-flight: two block builds never overlap (which used to enqueue far too many songs when the
 *    observer and a press competed). The previous build is cancelled and the latest one wins.
 *  - Real variety: the initial mood and rotation order are shuffled (it no longer always starts on
 *    "chill"), selections are shuffled, and recent tracks are avoided (no more repeats).
 */
object DjAutoController {

    /** [preparing] = building a block (show a spinner, disallow another action). */
    data class State(
        val moodId: String,
        val moodLabel: String,
        val segment: Int,
        val preparing: Boolean = false
    )

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var moodIndex = 0
    private var moodOrder: List<Int> = DjMoods.MOODS.indices.toList()
    private var favoritesProvider: (suspend () -> List<FullTrack>)? = null
    private var repoRef: SpotifyRepository? = null
    private var ytmRepoRef: YtMusicRepository? = null
    private var yandexRepoRef: YandexMusicRepository? = null
    private var musicCatalogRef: String = "spotify"
    // The app's own objects, one each for the process: what the session reads, plays and speaks with.
    private var platformRef: AppPlatform? = null
    private var playerRef: PlayerController? = null
    private var voiceRef: DjVoiceOutput? = null
    private var observerJob: kotlinx.coroutines.Job? = null
    private var segmentJob: kotlinx.coroutines.Job? = null
    private var advanceGuardId: String? = null
    /** Recently served ids, to avoid repeating them across blocks (rolling window). */
    private val recentTrackIds = ArrayDeque<String>()

    val isActive: Boolean get() = _state.value != null

    fun start(
        platform: AppPlatform,
        player: PlayerController,
        voice: DjVoiceOutput,
        repo: SpotifyRepository,
        favoritesProvider: suspend () -> List<FullTrack>,
        ytmRepo: YtMusicRepository? = null,
        yandexRepo: YandexMusicRepository? = null,
        musicCatalog: String = "spotify"
    ) {
        // Already active → ignore the re-press (avoids restarting the session and a second voice).
        if (isActive) return
        this.platformRef = platform
        this.playerRef = player
        this.voiceRef = voice
        this.repoRef = repo
        this.favoritesProvider = favoritesProvider
        this.ytmRepoRef = ytmRepo
        this.yandexRepoRef = yandexRepo
        this.musicCatalogRef = musicCatalog
        // Shuffle the initial mood + rotation order: it does not always start on "chill".
        this.moodOrder = DjMoods.MOODS.indices.shuffled()
        this.moodIndex = 0
        this.recentTrackIds.clear()
        voice.init()
        runSegment(first = true)
        startObserver(player)
    }

    /**
     * Auto-advance: when the last song of the block is about to end, the next mood is queued
     * automatically (without the user pressing anything). It does not advance while a block is being
     * prepared/built (avoids overlaps).
     */
    private fun startObserver(player: PlayerController) {
        observerJob?.cancel()
        advanceGuardId = null
        observerJob = scope.launch {
            player.state.collect { st ->
                val cs = _state.value ?: return@collect
                if (cs.preparing || segmentJob?.isActive == true) return@collect
                val cur = st.currentTrack ?: return@collect
                val q = st.queue
                val isLast = q.isNotEmpty() && q.last().id == cur.id
                val nearEnd = st.durationMs > 0 && st.positionMs >= st.durationMs - 10_000
                if (isLast && nearEnd && cur.id != advanceGuardId) {
                    advanceGuardId = cur.id
                    moodIndex++
                    runSegment(first = false)
                }
            }
        }
    }

    /** Advances to the next mood ("change mood" button / DJ icon on Track). */
    fun next() {
        if (!isActive) return
        moodIndex++
        runSegment(first = false)
    }

    fun stop() {
        segmentJob?.cancel(); segmentJob = null
        observerJob?.cancel(); observerJob = null
        advanceGuardId = null
        _state.value = null
        voiceRef?.stop()
    }

    private fun runSegment(first: Boolean) {
        val repo = repoRef ?: return
        val platform = platformRef ?: return
        val svc = playerRef ?: return
        // Single-flight: cancel any build in progress; only the latest request counts.
        segmentJob?.cancel()
        // Immediate (synchronous) feedback: the UI sees `preparing` before the async work starts.
        _state.value = (_state.value ?: State(moodId = "", moodLabel = "", segment = 0)).copy(preparing = true)
        // Reshuffle the order after a full lap, for more variety over time.
        if (moodIndex > 0 && moodIndex % moodOrder.size == 0) moodOrder = DjMoods.MOODS.indices.shuffled()
        val mood = DjMoods.MOODS[moodOrder[moodIndex % moodOrder.size]]
        segmentJob = scope.launch {
            val tracks = buildSegment(
                platform, repo, mood, ytmRepoRef, yandexRepoRef, musicCatalogRef
            )
            if (tracks.isEmpty()) {
                // Nothing to play: if this was the start, release the session (the button returns to
                // "Start"); if it was an advance, just drop the spinner and keep the current block.
                if (first) stop() else _state.value = _state.value?.copy(preparing = false)
                return@launch
            }
            // `first` starts the session from scratch. On advances (mood change or auto-advance) we
            // replace the pending block after the current track instead of stacking it on top of the
            // previous one; otherwise the old mood's songs would linger in the queue.
            if (first) svc.loadPlaylist(tracks, 0) else svc.replaceAutoQueueAfterCurrent(tracks)
            recentTrackIds.addAll(tracks.mapNotNull { it.id })
            while (recentTrackIds.size > 60) recentTrackIds.removeFirst()
            _state.value = State(mood.id, mood.label(), moodIndex + 1, preparing = false)
            // Spoken text uses the VOICE language (separate from app language), from DjPhrases.
            val phrase = DjPhrases.announce(DjSettings.voiceLanguage(platform), mood.id, first)
            voiceRef?.speak(phrase)
        }
    }

    private suspend fun buildSegment(
        platform: AppPlatform,
        repo: SpotifyRepository,
        mood: DjMood,
        ytmRepo: YtMusicRepository?,
        yandexRepo: YandexMusicRepository?,
        musicCatalog: String
    ): List<FullTrack> {
        val size = 5
        val source = DjSettings.autoSource(platform)
        val language = runCatching { com.varuna.rustify.platform.defaultLanguage() }.getOrDefault("en")
        // Spotify's editorial playlists are strongest with their canonical English names. The other
        // catalogues receive a query in the user's language instead of silently switching to English.
        val moodQuery = djCatalogMoodQuery(language, musicCatalog, mood.query, mood.russianQuery)

        // The preferred catalogue is tried first, but the other connected catalogues are not
        // ignored: a rate limit, network error or empty search on one provider must not leave the
        // DJ silent. Every provider is isolated so one failure cannot cancel the other searches.
        val catalogOrder = djCatalogSearchOrder(musicCatalog)
        val favs = buildList {
            for (catalog in catalogOrder) {
                val tracks = when (catalog) {
                    "ytm" -> runCatching { ytmRepo?.allFavorites?.map { it.toFullTrack() } ?: emptyList() }.getOrDefault(emptyList())
                    "yandex" -> runCatching { yandexRepo?.likedTracks()?.map { it.toFullTrack() } ?: emptyList() }.getOrDefault(emptyList())
                    else -> runCatching { favoritesProvider?.invoke() ?: emptyList() }.getOrDefault(emptyList())
                }
                addAll(tracks)
            }
        }.filter { it.id != null && it.name.isNotBlank() }
            .distinctBy { it.id }
            .distinctBy { trackIdentity(it) }

        val suggestions = buildList {
            for (catalog in catalogOrder) {
                val query = djCatalogMoodQuery(language, catalog, mood.query, mood.russianQuery)
                val tracks = when (catalog) {
                    "ytm" -> runCatching { ytmRepo?.search(query)?.tracks?.map { it.toFullTrack() } ?: emptyList() }
                        .getOrDefault(emptyList())
                    "yandex" -> runCatching { yandexRepo?.search(query)?.map { it.toFullTrack() } ?: emptyList() }
                        .getOrDefault(emptyList())
                    else -> runCatching { DjMoodTracks.of(repo, query) }.getOrDefault(emptyList())
                }
                addAll(tracks)
            }
        }.filter { it.id != null && it.name.isNotBlank() }
            .distinctBy { it.id }
            // Prefer the selected catalogue's copy when the same recording exists in more than one.
            .distinctBy { trackIdentity(it) }
            .shuffled()

        // Match favourites to the mood using artists from all successful catalogue searches.
        val moodArtists = HashSet<String>()
        suggestions.forEach { t -> t.artists.forEach { a -> moodArtists.add(norm(a.name)) } }
        val favForMood = favs.filter { fav -> fav.artists.any { norm(it.name) in moodArtists } }

        // Metadata-vector ranking (DjVectors): orders favorites by cosine similarity to the mood's
        // "sound" (the centroid of its suggestions) and shuffles the most relevant band for variety.
        val moodCentroid = DjVectors.centroid(suggestions)

        fun pick(avoidRecent: Boolean): List<FullTrack> {
            fun keep(list: List<FullTrack>) =
                list.filter { it.id != null && (!avoidRecent || it.id !in recentTrackIds) }
            fun pickFavs(pool: List<FullTrack>, n: Int): List<FullTrack> {
                val kept = keep(pool)
                if (kept.isEmpty()) return emptyList()
                return DjVectors.rankBySimilarity(kept, moodCentroid).take(maxOf(n * 4, n)).shuffled().take(n)
            }
            return when (source) {
                // Favorites only: those matching the mood (ranked); if too few, fall back to all.
                "favorites" -> pickFavs(if (favForMood.size >= 2) favForMood else favs, size)
                "discover" -> keep(suggestions).take(size)
                else /* balanced */ -> {
                    val f = pickFavs(if (favForMood.isNotEmpty()) favForMood else favs, 3)
                    val s = keep(suggestions).filter { sg -> f.none { it.id == sg.id } }.take(size - f.size)
                    interleave(f, s)
                }
            }.filter { it.id != null }.distinctBy { it.id }.take(size)
        }

        // First avoiding repeats; if the library is small and runs dry, retry without avoiding them.
        return pick(avoidRecent = true).ifEmpty { pick(avoidRecent = false) }
    }

    private fun trackIdentity(track: FullTrack): String =
        "${norm(track.name)}|${norm(track.artists.firstOrNull()?.name.orEmpty())}"

    private fun norm(s: String): String = s.trim().lowercase()

    private fun interleave(a: List<FullTrack>, b: List<FullTrack>): List<FullTrack> {
        val out = ArrayList<FullTrack>(a.size + b.size)
        val ia = a.iterator(); val ib = b.iterator()
        while (ia.hasNext() || ib.hasNext()) {
            if (ia.hasNext()) out.add(ia.next())
            if (ib.hasNext()) out.add(ib.next())
        }
        return out
    }
}
