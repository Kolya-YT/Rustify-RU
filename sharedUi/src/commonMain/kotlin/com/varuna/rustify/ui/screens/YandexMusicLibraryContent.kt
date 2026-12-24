package com.varuna.rustify.ui.screens
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.YandexAccountSession
import com.varuna.rustify.bridge.YandexMusicRepository
import com.varuna.rustify.bridge.YandexTrack
import com.varuna.rustify.bridge.TrackFavorites
import com.varuna.rustify.ui.LocalAppPlatform
import kotlinx.coroutines.launch
import com.varuna.rustify.ui.resources.Res
import com.varuna.rustify.ui.resources.yandex_not_connected
import com.varuna.rustify.ui.resources.yandex_search_empty
import com.varuna.rustify.ui.resources.yandex_no_results
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
@Composable fun YandexMusicLibraryContent(repo:YandexMusicRepository,searchQuery:String,onTrackClick:(List<FullTrack>,Int)->Unit,currentTrackId:String?) {
 var tracks by remember { mutableStateOf<List<YandexTrack>>(emptyList()) }
 var loading by remember { mutableStateOf(false) }
 var error by remember { mutableStateOf<String?>(null) }
 val query=searchQuery.trim()
 val platform=LocalAppPlatform.current
 val scope=rememberCoroutineScope()
 LaunchedEffect(query,YandexAccountSession.account) {
  tracks=emptyList();error=null
  if(!YandexAccountSession.isConnected){loading=false;return@LaunchedEffect}
  loading=true
  if(query.isNotBlank()) delay(300)
  try{tracks=if(query.isBlank()) repo.likedTracks() else repo.search(query)}catch(e:Exception){error=e.message?:"Yandex Music request failed"}finally{loading=false}
 }
 when {
  !YandexAccountSession.isConnected -> Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){Text(stringResource(Res.string.yandex_not_connected),color=Color.Gray)}
  loading -> Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){CircularProgressIndicator(color=Color(0xFF1DB954))}
  error!=null -> Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){Text(error.orEmpty(),color=Color(0xFFFFB74D))}
  tracks.isEmpty() -> Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){Text(stringResource(Res.string.yandex_no_results),color=Color.Gray)}
  tracks.isEmpty() && query.isBlank() -> Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){Text("В Яндекс Музыке пока нет понравившихся треков",color=Color.Gray)}
  else -> LazyColumn(Modifier.fillMaxSize()) {
   itemsIndexed(tracks,key={_,track->track.id}){index,track->
    val full=track.toFullTrack()
    Row(Modifier.fillMaxWidth().clickable{onTrackClick(tracks.map{it.toFullTrack()},index)}.padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
     AsyncImage(model=track.coverUrl,contentDescription=null,modifier=Modifier.size(48.dp))
     Spacer(Modifier.size(12.dp))
     Column(Modifier.weight(1f)){
      Text(track.title,color=if(full.id==currentTrackId)Color(0xFF1DB954)else Color.White,maxLines=1)
      Text(track.artists.joinToString{it.name},color=Color.Gray,fontSize=12.sp,maxLines=1)
     }
     IconButton(onClick={scope.launch{TrackFavorites.toggle(platform.filesDir,full)}}) {
      Icon(if(TrackFavorites.isSaved(platform.filesDir,full)) Icons.Default.Favorite else Icons.Default.FavoriteBorder,contentDescription="В избранное",tint=if(TrackFavorites.isSaved(platform.filesDir,full)) Color(0xFF1DB954) else Color.Gray)
     }
    }
   }
  }
 }
}
