package com.varuna.rustify.bridge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import com.varuna.rustify.audio.AudioBackendSettings
import com.varuna.rustify.audio.YandexAudioSource
import com.varuna.rustify.audio.YandexSettings
import com.varuna.rustify.ui.AppPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
object YandexAccountSession {
 var account by mutableStateOf<YandexAccount?>(null); private set
 var busy by mutableStateOf(false); private set
 var problem by mutableStateOf<String?>(null); private set
 val likedTrackIds = mutableStateListOf<String>()
 val isConnected:Boolean get()=account!=null
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
 private var platform:AppPlatform?=null
 fun start(platform:AppPlatform) {
  if(this.platform!=null)return
  this.platform=platform
  val token=platform.prefs().getString(YandexSettings.KEY_TOKEN)?.takeIf{it.isNotBlank()}?:return
  scope.launch {
   busy=true
   try { account=CoreRequests.ymSignIn(token); likedTrackIds.clear(); likedTrackIds.addAll(runCatching { CoreRequests.ymLikedTracks() }.getOrDefault(emptyList()).map { it.substringBefore(":") }); AudioBackendSettings.enable(platform.prefs(),YandexAudioSource.ID); problem=null }
   catch(e:Exception){ account=null; problem=e.message?: "Yandex authorization failed" }
   finally { busy=false }
  }
 }
 suspend fun connect(token:String):Boolean {
  val store=platform?.prefs()?:return false
  if(token.isBlank())return false
  busy=true; problem=null
  return try {
   val connected=CoreRequests.ymSignIn(token.trim())
   store.putString(YandexSettings.KEY_TOKEN,token.trim())
   account=connected
   likedTrackIds.clear(); likedTrackIds.addAll(runCatching { CoreRequests.ymLikedTracks() }.getOrDefault(emptyList()).map { it.substringBefore(":") })
   AudioBackendSettings.enable(store,YandexAudioSource.ID)
   true
  } catch(e:Exception){account=null;problem=e.message?: "Yandex authorization failed";false}
  finally {busy=false}
 }
 fun isLiked(trackId: String): Boolean = likedTrackIds.contains(trackId)
 suspend fun toggleLike(trackId: String, albumId: String = ""): Boolean {
  if (!isConnected || trackId.isBlank()) return false
  val liked = !isLiked(trackId)
  val wireId = if (albumId.isBlank()) trackId else "$trackId:$albumId"
  return try {
   CoreRequests.ymLike(wireId, liked)
   if (liked) likedTrackIds.add(trackId) else likedTrackIds.remove(trackId)
   true
  } catch (e: Exception) {
   problem = e.message ?: "Не удалось изменить избранное Яндекс Музыки"
   false
  }
 }
 suspend fun disconnect() {
  platform?.prefs()?.remove(YandexSettings.KEY_TOKEN)
  account=null;problem=null;likedTrackIds.clear()
  runCatching { CoreRequests.ymSignOut() }
 }
}
