package com.varuna.rustify.audio
import com.varuna.rustify.bridge.CoreRequests
import com.varuna.rustify.bridge.FullTrack
import com.varuna.rustify.bridge.TrackRef
import com.varuna.rustify.ui.AppFile
import kotlinx.coroutines.Dispatchers
import com.varuna.rustify.platform.IO
import kotlinx.coroutines.withContext
class YandexAudioSource(private val env:AudioSourceEnvironment):AudioSourceProvider {
 override val capabilities=AudioSourceCapabilities(id=ID,canStream=true,canDownload=false,requiresToken=true,maxQualityKbps=320)
 override suspend fun isAvailableFor(track:FullTrack):Boolean=TrackRef.parse(track.id) is TrackRef.Yandex && YandexSettings.token(env.settings).isNotBlank()
 override suspend fun resolveStreamUrl(track:FullTrack,hint:String?):Result<StreamInfo> = withContext(Dispatchers.IO) {
  runCatching {
   val id=(TrackRef.parse(track.id) as? TrackRef.Yandex)?.trackId ?: error("not a Yandex Music track")
   val stream=CoreRequests.ymStream(id)
   require(stream.url.startsWith("https://")) { "Yandex returned an invalid stream URL" }
   StreamInfo(uri=stream.url,expiresAtMs=stream.expiresAtMs.takeIf{it>0L},mimeType=stream.mimeType)
  }
 }
 override suspend fun downloadTo(track:FullTrack,dst:AppFile,onProgress:(Int)->Unit):Result<AppFile> = Result.failure(UnsupportedOperationException("Yandex downloads are not supported by this provider"))
 companion object { const val ID="yandex" }
}
