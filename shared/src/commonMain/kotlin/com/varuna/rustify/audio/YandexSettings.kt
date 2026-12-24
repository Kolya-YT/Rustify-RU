package com.varuna.rustify.audio
import com.varuna.rustify.platform.KeyValueStore
object YandexSettings {
 const val KEY_TOKEN="yandex_music_oauth_token"
 fun token(settings:KeyValueStore):String=settings.getString(KEY_TOKEN).orEmpty()
}
