package com.varuna.rustify.bridge

class YandexMusicRepository {
    suspend fun search(query: String): List<YandexTrack> =
        if (query.isBlank()) emptyList() else CoreRequests.ymSearch(query.trim()).tracks

    suspend fun track(id: String): YandexTrack = CoreRequests.ymTrack(id)

    suspend fun likedTracks(): List<YandexTrack> = CoreRequests.ymLikedLibrary().tracks

    suspend fun similar(id: String): List<YandexTrack> =
        if (id.isBlank()) emptyList() else CoreRequests.ymSimilar(id).tracks

    suspend fun newReleases(): List<YandexTrack> = CoreRequests.ymNewReleases().tracks
}
