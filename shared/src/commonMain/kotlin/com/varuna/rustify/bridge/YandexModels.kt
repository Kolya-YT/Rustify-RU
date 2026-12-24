package com.varuna.rustify.bridge
import kotlinx.serialization.Serializable
@Serializable data class YandexAccount(val uid:String="",val login:String="",val displayName:String="")
@Serializable data class YandexArtist(val id:String="",val name:String="")
@Serializable data class YandexTrack(val id:String="",val title:String="",val artists:List<YandexArtist> = emptyList(),val albumId:String="",val albumTitle:String="",val durationMs:Long=0L,val coverUrl:String="",val explicit:Boolean=false,val available:Boolean=true) {
 fun toFullTrack()=FullTrack(id="ym:$id",name=title,externalUri=if(albumId.isNotBlank()) "https://music.yandex.ru/album/$albumId/track/$id" else "https://music.yandex.ru/track/$id",explicit=explicit,durationMs=durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),isrc="",artists=artists.map{SimpleArtist(it.id,it.name,"",null)},album=SimpleAlbum(albumId,albumTitle,"",null,null,if(coverUrl.isBlank()) emptyList() else listOf(SpotifyImage(coverUrl,720,720)),emptyList(),null))
}
@Serializable data class YandexSearchResults(val tracks:List<YandexTrack> = emptyList())
@Serializable data class YandexStream(val url:String="",val expiresAtMs:Long=0L,val mimeType:String="audio/mpeg")
