package com.varuna.rustify.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.varuna.rustify.dj.HomeMix
import com.varuna.rustify.ui.theme.liquidGlass
import com.varuna.rustify.ui.resources.Res
import com.varuna.rustify.ui.resources.home_mix_description
import com.varuna.rustify.ui.resources.home_mix_my
import com.varuna.rustify.ui.resources.home_mix_discoveries
import com.varuna.rustify.ui.resources.home_mix_favorites
import com.varuna.rustify.ui.resources.home_mix_new_releases
import com.varuna.rustify.ui.resources.home_mix_filter_all
import com.varuna.rustify.ui.resources.home_mix_filter_spotify
import com.varuna.rustify.ui.resources.home_mix_filter_ytm
import com.varuna.rustify.ui.resources.home_mix_filter_yandex
import com.varuna.rustify.ui.resources.home_mix_tracks
import com.varuna.rustify.ui.resources.home_mix_loading
import com.varuna.rustify.ui.resources.home_mix_new_releases_description
import com.varuna.rustify.ui.resources.home_new_releases
import com.varuna.rustify.ui.resources.home_mixes_title
import org.jetbrains.compose.resources.stringResource

/** Source-filtered, playable mixes. Only services with a usable mix are offered as filters. */
@Composable
fun HomeMixesRow(
    mixes: List<HomeMix>,
    loading: Boolean,
    selectedSource: String,
    onSourceChange: (String) -> Unit,
    onPlay: (List<com.varuna.rustify.bridge.FullTrack>) -> Unit
) {
    val options = buildList {
        add("all" to Res.string.home_mix_filter_all)
        if (mixes.any { it.source == "spotify" }) add("spotify" to Res.string.home_mix_filter_spotify)
        if (mixes.any { it.source == "ytm" }) add("ytm" to Res.string.home_mix_filter_ytm)
        if (mixes.any { it.source == "yandex" }) add("yandex" to Res.string.home_mix_filter_yandex)
    }
    val availableSources = options.map { it.first }
    LaunchedEffect(selectedSource, availableSources) {
        if (selectedSource != "all" && selectedSource !in availableSources) onSourceChange("all")
    }
    val visible = if (selectedSource == "all") mixes else mixes.filter { it.source == selectedSource }

    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(Res.string.home_mixes_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = Color.White)
            )
            if (loading) {
                Text("…", color = Color.Gray, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (id, label) ->
                FilterChip(
                    selected = selectedSource == id,
                    onClick = { onSourceChange(id) },
                    label = { Text(stringResource(label), maxLines = 1) }
                )
            }
        }
        if (visible.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(visible, key = { it.id }) { mix ->
                    HomeMixCard(mix = mix, onClick = { onPlay(mix.tracks) })
                }
            }
        } else if (loading) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(Res.string.home_mix_loading),
                color = Color.Gray,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun HomeMixCard(mix: HomeMix, onClick: () -> Unit) {
    val sourceLabel = when (mix.source) {
        "all" -> stringResource(Res.string.home_mix_filter_all)
        "spotify" -> "Spotify"
        "ytm" -> "YouTube Music"
        else -> stringResource(Res.string.home_mix_filter_yandex)
    }
    val cover = mix.tracks.firstOrNull()?.album?.images?.firstOrNull()?.url
    Card(
        onClick = onClick,
        modifier = Modifier.width(190.dp).liquidGlass(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(Modifier.padding(10.dp)) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(9.dp))
            )
            Spacer(Modifier.height(9.dp))
            val title = stringResource(
                when (mix.type) {
                    "my_mix" -> Res.string.home_mix_my
                    "discoveries" -> Res.string.home_mix_discoveries
                    "favorites" -> Res.string.home_mix_favorites
                    "new_releases" -> Res.string.home_mix_new_releases
                    else -> Res.string.home_mixes_title
                }
            )
            Text(
                title,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(
                    if (mix.type == "new_releases") Res.string.home_mix_new_releases_description
                    else Res.string.home_mix_description,
                    sourceLabel
                ),
                color = Color.LightGray,
                fontSize = 11.sp,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(Res.string.home_mix_tracks, mix.tracks.size),
                color = Color(0xFF1DB954),
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
