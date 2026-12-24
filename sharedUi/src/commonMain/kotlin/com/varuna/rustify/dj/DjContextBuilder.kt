package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.metrics.ListeningTracker
import com.varuna.rustify.ui.AppPlatform

/**
 * Builds the [DjContext] from signals that already exist, read-only:
 *  - Top artists / tracks from the listening history, as the core ranks them for the Metrics screen
 *    ([ListeningTracker.stats] over all time). This used to be a second copy of that aggregation,
 *    over every event as a `JSONObject`; since 4.0 the ranking exists once.
 *  - Player state (current track + queue preview) passed in by the caller.
 */
object DjContextBuilder {

    suspend fun build(
        platform: AppPlatform,
        nowPlaying: FullTrack?,
        queue: List<FullTrack>,
        topN: Int = 10
    ): DjContext {
        val stats = runCatching {
            ListeningTracker.stats(platform, 0L, com.varuna.rustify.platform.currentTimeMillis() + 1)
        }.getOrNull()

        val recentArtists = stats?.recent.orEmpty().flatMap { it.artistNames }.filter { it.isNotBlank() }.distinct()
        val topArtists = (recentArtists + stats?.topArtists.orEmpty().map { it.name })
            .filter { it.isNotBlank() }.distinct().take(topN)
        // Recent listening is the strongest signal for a home mix: prefer what the person played
        // lately, then fill the remaining slots with their all-time favourites.
        val recentTracks = stats?.recent.orEmpty().map { event ->
            val artist = event.artistNames.firstOrNull().orEmpty()
            when {
                event.trackName.isBlank() -> ""
                artist.isBlank() -> event.trackName
                else -> "$artist — ${event.trackName}"
            }
        }.filter { it.isNotBlank() }.distinct()
        val topTracks = (recentTracks + stats?.topTracks.orEmpty().map {
            if (it.subtitle.isNotBlank()) "${it.subtitle.substringBefore(", ")} — ${it.name}" else it.name
        }).distinct().take(topN)

        val language = runCatching {
            com.varuna.rustify.platform.defaultLanguage()
        }.getOrDefault("en")

        val nowStr = nowPlaying?.let { fmt(it) }
        // Queue preview: up to 10 tracks after the current one, so the DJ does not repeat what is already queued.
        val queuePreview = queue.take(10).map { fmt(it) }

        return DjContext(
            topArtists = topArtists,
            topTracks = topTracks,
            nowPlaying = nowStr,
            queuePreview = queuePreview,
            language = language
        )
    }

    private fun fmt(t: FullTrack): String {
        val artist = t.artists.firstOrNull()?.name.orEmpty()
        return if (artist.isNotBlank()) "$artist — ${t.name}" else t.name
    }
}
