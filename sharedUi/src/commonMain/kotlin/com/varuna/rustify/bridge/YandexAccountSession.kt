package com.varuna.rustify.bridge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
 val isConnected:Boolean get()=account!=null
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
 private var platform:AppPlatform?=null
 fun start(platform:AppPlatform) {
  if(this.platform!=null)return
  this.platform=platform
  val token=platform.prefs().getString(YandexSettings.KEY_TOKEN)?.takeIf{it.isNotBlank()}?:return
  scope.launch {
   busy=true
   try { account=CoreRequests.ymSignIn(token); AudioBackendSettings.enable(platform.prefs(),YandexAudioSource.ID); problem=null }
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
   AudioBackendSettings.enable(store,YandexAudioSource.ID)
   true
  } catch(e:Exception){account=null;problem=e.message?: "Yandex authorization failed";false}
  finally {busy=false}
 }
 suspend fun disconnect() {
  platform?.prefs()?.remove(YandexSettings.KEY_TOKEN)
  account=null;problem=null
  runCatching { CoreRequests.ymSignOut() }
 }
}
