package com.varuna.rustify.dj

import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SimpleArtist
import com.varuna.rustify.metrics.PlayEvent
import com.varuna.rustify.metrics.PlayStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MusicRecommendationRankerTest {
    private fun track(id: String, title: String, artist: String, isrc: String = "") =
        FullTrack(id = id, name = title, artists = listOf(SimpleArtist(name = artist)), isrc = isrc)

    @Test
    fun keepsTheSeventyThirtyFamiliarToDiscoveryBalance() {
        val familiar = (0 until 28).map {
            RecommendationCandidate(track("known-$it", "Known song $it", "Known artist $it"), true)
        }
        val discoveries = (0 until 12).map {
            RecommendationCandidate(track("new-$it", "New song $it", "New artist $it"), false)
        }
        val ranked = RecommendationRanker.rank(familiar + discoveries, PlayStats(), emptySet(), emptySet(), 40)
        assertEquals(40, ranked.size)
        assertEquals(28, ranked.count { it.id?.startsWith("known-") == true })
    }

    @Test
    fun limitsEveryArtistToTwoTracksInEachFortyTrackWindow() {
        val candidates = buildList {
            repeat(10) { add(RecommendationCandidate(track("same-$it", "Same $it", "One artist"), true)) }
            repeat(50) { add(RecommendationCandidate(track("other-$it", "Other $it", "Artist $it"), false)) }
        }
        val ranked = RecommendationRanker.rank(candidates, PlayStats(), emptySet(), emptySet(), 40)
        assertTrue(ranked.count { it.artists.firstOrNull()?.name == "One artist" } <= 2)
    }

    @Test
    fun mergesTheSameRecordingAcrossProvidersByIsrc() {
        val spotify = track("spotify-id", "Same song", "Same artist", "USABC2600001")
        val ytm = track("ytm:video-id", "Same song", "Same artist", "usabc2600001")
        val ranked = RecommendationRanker.rank(
            listOf(RecommendationCandidate(spotify, false), RecommendationCandidate(ytm, true)),
            PlayStats(), emptySet(), emptySet(), 40
        )
        assertEquals(1, ranked.size)
    }

    @Test
    fun recentlyShownAndSkippedTracksReceiveRankingPenalties() {
        val shown = track("shown-id", "Shown", "Artist A")
        val skipped = track("skipped-id", "Skipped", "Artist B")
        val fresh = track("fresh-id", "Fresh", "Artist C")
        val ranked = RecommendationRanker.rank(
            listOf(
                RecommendationCandidate(shown, true),
                RecommendationCandidate(skipped, true),
                RecommendationCandidate(fresh, true)
            ),
            PlayStats(), setOf(RecommendationRanker.canonicalKey(shown)), setOf("skipped-id"), 3
        )
        assertEquals("fresh-id", ranked.first().id)
    }

    @Test
    fun allEightAccountCombinationsKeepAnonymousYtmAvailable() {
        for (mask in 0 until 8) {
            val spotify = mask and 1 != 0
            val ytm = mask and 2 != 0
            val yandex = mask and 4 != 0
            val active = RecommendationProviderMatrix.activeIds(spotify, ytm, yandex)
            assertTrue("ytm" in active)
            assertEquals(spotify, "spotify" in active)
            assertEquals(yandex, "yandex" in active)
        }
    }

    @Test
    fun historyArtistsAndTrackIdsCountAsFamiliarSignals() {
        val played = track("played-id", "Played song", "Known artist")
        val fromHistory = RecommendationCandidate(track("other-id", "Other song", "Known artist"), false)
        val stats = PlayStats(
            recent = listOf(PlayEvent(trackId = "played-id", trackName = "Played song", artistNames = listOf("Known artist"))),
        )
        val ranked = RecommendationRanker.rank(listOf(fromHistory, RecommendationCandidate(played, false)), stats, emptySet(), emptySet(), 2)
        assertEquals(2, ranked.size)
    }
}
