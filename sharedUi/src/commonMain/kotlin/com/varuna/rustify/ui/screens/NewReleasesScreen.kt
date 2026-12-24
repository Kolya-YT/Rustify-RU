package com.varuna.rustify.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import coil3.compose.AsyncImage
import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.SimpleAlbum
import com.varuna.rustify.bridge.SpotifyImage
import com.varuna.rustify.bridge.SpotifyRepository
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YandexTrack
import com.varuna.rustify.bridge.YtmAccountSession
import com.varuna.rustify.bridge.YtmAlbumSlim
import com.varuna.rustify.bridge.YtMusicRepository
import com.varuna.rustify.bridge.toFullTrack
import com.varuna.rustify.ui.resources.*
import com.varuna.rustify.ui.theme.liquidGlass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private data class ReleaseCard(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val yandexTracks: List<FullTrack> = emptyList()
)

private fun yandexReleaseCards(tracks: List<YandexTrack>): List<ReleaseCard> =
    tracks.asSequence()
        .filter { it.available && it.albumId.isNotBlank() && it.albumTitle.isNotBlank() }
        .groupBy { it.albumId }
        .map { (albumId, albumTracks) ->
            val first = albumTracks.first()
            ReleaseCard(
                key = "yandex:$albumId",
                title = first.albumTitle,
                subtitle = first.artists.joinToString(", ") { it.name },
                coverUrl = first.coverUrl,
                yandexTracks = albumTracks.map { it.toFullTrack() }
            )
        }

/**
 * Unified new-releases catalogue. Every provider is queried only when its account is connected;
 * a provider that fails or has no releases does not block the others.
 */
@Composable
fun NewReleasesScreen(
    spotifyRepo: SpotifyRepository,
    ytmRepo: YtMusicRepository,
    yandexRepo: YandexMusicRepository,
    onBackClick: () -> Unit,
    onAlbumClick: (String, String, List<SpotifyImage>) -> Unit,
    onYtmAlbumClick: (String, String) -> Unit,
    onPlayTracks: (List<FullTrack>, Int) -> Unit
) {
    val spotifyConnected = remember { spotifyRepo.hasSavedSession() }
    val ytmConnected = YtmAccountSession.isConnected
    val yandexConnected = YandexAccountSession.isConnected
    val spotifyAlbums = remember { mutableStateListOf<SimpleAlbum>() }
    val ytmAlbums = remember { mutableStateListOf<YtmAlbumSlim>() }
    var yandexAlbums by remember { mutableStateOf<List<ReleaseCard>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var nextOffset by remember { mutableStateOf<Int?>(0) }
    var hasMore by remember { mutableStateOf(true) }
    var selectedSource by remember { mutableStateOf("all") }
    val gridState = rememberLazyGridState()

    suspend fun fetchSpotify(offset: Int) {
        val page = spotifyRepo.getNewReleases(limit = 20, offset = offset)
        spotifyAlbums.addAll(page.items)
        nextOffset = page.nextOffset
        hasMore = page.hasMore && page.nextOffset != null
    }

    LaunchedEffect(spotifyConnected, ytmConnected, yandexConnected) {
        isLoading = true
        spotifyAlbums.clear()
        ytmAlbums.clear()
        yandexAlbums = emptyList()
        nextOffset = 0
        hasMore = true
        try {
            coroutineScope {
                if (spotifyConnected) launch {
                    try { fetchSpotify(0) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
                }
                if (ytmConnected) launch {
                    try {
                        ytmRepo.ensureHome(emptyList())
                        ytmAlbums.addAll(ytmRepo.home?.shelves
                            ?.firstOrNull { it.id == "new_albums" }?.albums.orEmpty())
                    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
                }
                if (yandexConnected) launch {
                    try { yandexAlbums = yandexReleaseCards(yandexRepo.newReleases()) }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
                }
            }
        } finally {
            isLoading = false
        }
    }

    // Spotify's feed is paginated; other providers return their current release shelf in one request.
    LaunchedEffect(gridState, selectedSource, hasMore, isLoading) {
        if (selectedSource != "all" && selectedSource != "spotify") return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { last ->
                val spotifyVisibleCount = spotifyAlbums.size
                if (last != null && hasMore && !isLoading && !isLoadingMore &&
                    spotifyVisibleCount > 0 && last >= spotifyVisibleCount - 4 && last <= spotifyVisibleCount) {
                    val offset = nextOffset ?: return@collect
                    isLoadingMore = true
                    try { fetchSpotify(offset) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { hasMore = false }
                    finally { isLoadingMore = false }
                }
            }
    }

    val filters = buildList {
        add("all" to Res.string.home_mix_filter_all)
        if (spotifyConnected) add("spotify" to Res.string.home_mix_filter_spotify)
        if (ytmConnected) add("ytm" to Res.string.home_mix_filter_ytm)
        if (yandexConnected) add("yandex" to Res.string.home_mix_filter_yandex)
    }
    val showSpotify = selectedSource == "all" || selectedSource == "spotify"
    val showYtm = selectedSource == "all" || selectedSource == "ytm"
    val showYandex = selectedSource == "all" || selectedSource == "yandex"
    val hasReleases = (showSpotify && spotifyAlbums.isNotEmpty()) ||
        (showYtm && ytmAlbums.isNotEmpty()) || (showYandex && yandexAlbums.isNotEmpty())

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 40.dp, start = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.settings_back), tint = Color.White)
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(Res.string.new_releases_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            filters.forEach { (source, label) ->
                FilterChip(
                    selected = selectedSource == source,
                    onClick = { selectedSource = source },
                    label = { Text(stringResource(label), maxLines = 1) }
                )
            }
        }

        when {
            isLoading && !hasReleases -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF1DB954))
            }
            !hasReleases -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (!spotifyConnected && !ytmConnected && !yandexConnected)
                        stringResource(Res.string.new_releases_connect_service)
                    else stringResource(Res.string.new_releases_empty),
                    color = Color.Gray,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showSpotify && spotifyAlbums.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        ReleaseSectionTitle("Spotify")
                    }
                    items(spotifyAlbums, key = { "spotify:${it.id}" }) { album ->
                        ReleaseAlbumCard(
                            title = album.name,
                            subtitle = album.artists.joinToString(", ") { it.name },
                            cover = album.images.firstOrNull()?.url,
                            source = "Spotify",
                            onClick = { onAlbumClick(album.id, album.name, album.images) }
                        )
                    }
                }
                if (showYtm && ytmAlbums.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        ReleaseSectionTitle("YouTube Music")
                    }
                    items(ytmAlbums, key = { "ytm:${it.browseId}" }) { album ->
                        ReleaseAlbumCard(
                            title = album.title,
                            subtitle = album.year?.toString().orEmpty(),
                            cover = album.thumbnailUrl,
                            source = "YouTube Music",
                            onClick = { onYtmAlbumClick(album.browseId, album.title) }
                        )
                    }
                }
                if (showYandex && yandexAlbums.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        ReleaseSectionTitle(stringResource(Res.string.home_mix_filter_yandex))
                    }
                    items(yandexAlbums, key = { it.key }) { album ->
                        ReleaseAlbumCard(
                            title = album.title,
                            subtitle = album.subtitle,
                            cover = album.coverUrl,
                            source = stringResource(Res.string.home_mix_filter_yandex),
                            onClick = { onPlayTracks(album.yandexTracks, 0) }
                        )
                    }
                }
                if (isLoadingMore) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color(0xFF1DB954))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = Color(0xFF1DB954),
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun ReleaseAlbumCard(
    title: String,
    subtitle: String,
    cover: String?,
    source: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .liquidGlass(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
        ) {
            if (!cover.isNullOrBlank()) {
                AsyncImage(
                    model = cover,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("♫", color = Color.LightGray, fontSize = 32.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle.ifBlank { source }, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
        Text(source, color = Color(0xFF1DB954), maxLines = 1, fontSize = 10.sp)
    }
}
