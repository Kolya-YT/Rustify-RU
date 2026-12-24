// core_engine/src/yandex.rs
//
// Yandex Music's undocumented web API. The user's access token stays in the app's settings store
// and is sent only to api.music.yandex.net. OAuth Device Flow uses the public credentials shipped
// with Yandex's Android client; the user's password is entered only on Yandex's own page.

use crate::env::{Env, EnvError, HttpRequest, Method};
use crate::errors::{Classify, ErrorKind};
use base64::Engine as _;
use hmac::{Hmac, Mac};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sha2::Sha256;
use std::fmt;
use std::sync::Mutex;
use url::form_urlencoded;

const API: &str = "https://api.music.yandex.net";
const OAUTH: &str = "https://oauth.yandex.ru";
const MUSIC_OAUTH_CLIENT_ID: &str = "23cabbbdc6cd418abb4b39c32c41195d";
const MUSIC_OAUTH_CLIENT_SECRET: &str = "53bc75238f0c4d08a118e51fe9203300";
const CLIENT: &str = "YandexMusicDesktopAppWindows/5.95.0";
const SIGN_KEY: &[u8] = b"kzqU4XhfCaY6B6JTHODeq5";
const TIMEOUT_MS: u64 = 15_000;
const STREAM_TTL_MS: u64 = 45_000;

static TOKEN: Mutex<Option<String>> = Mutex::new(None);
static USER_ID: Mutex<Option<String>> = Mutex::new(None);

#[derive(Debug, Clone, PartialEq)]
pub enum YandexError {
    NotAuthenticated,
    Network(String),
    Status(u16, String),
    InvalidResponse(String),
}

impl fmt::Display for YandexError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::NotAuthenticated => write!(f, "Yandex Music: account is not connected"),
            Self::Network(message) => write!(f, "Yandex Music network error: {message}"),
            Self::Status(status, message) => write!(f, "Yandex Music HTTP {status}: {message}"),
            Self::InvalidResponse(message) => write!(f, "Yandex Music response: {message}"),
        }
    }
}

impl std::error::Error for YandexError {}

impl Classify for YandexError {
    fn kind(&self) -> ErrorKind {
        match self {
            Self::NotAuthenticated | Self::Status(401, _) => ErrorKind::Auth,
            Self::Network(_) => ErrorKind::Transient,
            Self::Status(429, _) => ErrorKind::RateLimited,
            Self::Status(status, _) if (500..600).contains(status) => ErrorKind::Transient,
            Self::Status(_, _) | Self::InvalidResponse(_) => ErrorKind::Permanent,
        }
    }
}

impl From<EnvError> for YandexError {
    fn from(error: EnvError) -> Self {
        match error {
            EnvError::Fetch(message) => Self::Network(message),
            other => Self::InvalidResponse(other.message()),
        }
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct YandexAccount {
    pub uid: String,
    pub login: String,
    pub display_name: String,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct YandexDeviceCode {
    pub device_code: String,
    pub user_code: String,
    pub verification_url: String,
    pub interval: u64,
    pub expires_in: u64,
}

#[derive(Debug, Clone, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct YandexDeviceAuthPoll {
    pub pending: bool,
    pub access_token: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct YandexArtist {
    pub id: String,
    pub name: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct YandexTrack {
    pub id: String,
    pub title: String,
    pub artists: Vec<YandexArtist>,
    pub album_id: String,
    pub album_title: String,
    pub duration_ms: u64,
    pub cover_url: String,
    pub explicit: bool,
    pub available: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct YandexSearchResults {
    pub tracks: Vec<YandexTrack>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct YandexStream {
    pub url: String,
    pub expires_at_ms: u64,
    pub mime_type: String,
}

fn token() -> Result<String, YandexError> {
    TOKEN.lock().unwrap_or_else(|e| e.into_inner()).clone().ok_or(YandexError::NotAuthenticated)
}

fn value_id(value: &Value) -> String {
    value.as_str().map(str::to_owned).or_else(|| value.as_i64().map(|n| n.to_string())).unwrap_or_default()
}

fn liked_track_ids_from_response(response: &Value) -> Result<Vec<String>, YandexError> {
    let tracks = response["result"]["library"]["tracks"].as_array()
        .ok_or_else(|| YandexError::InvalidResponse("liked tracks response contained no library.tracks array".into()))?;
    Ok(tracks.iter().map(|item| {
        let id = value_id(&item["id"]);
        let album_id = value_id(&item["albumId"]);
        // Yandex uses albumId = 0 for tracks that are not attached to an album.
        if id.is_empty() || album_id.is_empty() || album_id == "0" { id } else { format!("{id}:{album_id}") }
    }).filter(|id| !id.is_empty()).collect())
}

fn map_track(value: &Value) -> Option<YandexTrack> {
    let id = value_id(&value["id"]);
    let title = value["title"].as_str().unwrap_or_default().to_owned();
    if id.is_empty() || title.is_empty() { return None; }
    let artists = value["artists"].as_array().into_iter().flatten().map(|artist| YandexArtist {
        id: value_id(&artist["id"]),
        name: artist["name"].as_str().unwrap_or_default().to_owned(),
    }).filter(|artist| !artist.name.is_empty()).collect();
    let album = value["albums"].as_array().and_then(|albums| albums.first());
    let album_id = album.map(|a| value_id(&a["id"])).unwrap_or_default();
    let album_title = album.and_then(|a| a["title"].as_str()).unwrap_or_default().to_owned();
    let cover = value["coverUri"].as_str().or_else(|| album.and_then(|a| a["coverUri"].as_str())).unwrap_or_default();
    let cover_url = if cover.is_empty() { String::new() } else {
        format!("https://{}", cover.replace("%%", "400x400").trim_start_matches("https://"))
    };
    Some(YandexTrack {
        id,
        title,
        artists,
        album_id,
        album_title,
        duration_ms: value["durationMs"].as_u64().unwrap_or(0),
        cover_url,
        explicit: value["contentWarning"].as_str().map(|s| s == "explicit").unwrap_or(false),
        available: value["available"].as_bool().unwrap_or(true),
    })
}

async fn get<E: Env>(path_and_query: &str, access_token: &str) -> Result<Value, YandexError> {
    let response = E::fetch(
        HttpRequest::new(Method::Get, format!("{API}{path_and_query}"))
            .header("Authorization", format!("OAuth {access_token}"))
            .header("X-Yandex-Music-Client", CLIENT)
            .header("Accept", "application/json")
            .timeout_ms(TIMEOUT_MS),
    ).await?;
    if !response.is_success() {
        if response.status == 401 { return Err(YandexError::NotAuthenticated); }
        return Err(YandexError::Status(response.status, response.text()));
    }
    response.json::<Value>().map_err(Into::into)
}

/// Starts Yandex Music's supported OAuth Device Flow. The user authenticates on Yandex's
/// own page; Rustify never receives or stores the account password.
pub async fn device_auth_start<E: Env>() -> Result<YandexDeviceCode, YandexError> {
    let device_id = format!("{:010}", E::now_ms().max(0) % 10_000_000_000i64);
    let pairs = [
        ("client_id", MUSIC_OAUTH_CLIENT_ID),
        ("device_id", device_id.as_str()),
        ("device_name", "Rustify"),
    ];
    let response = E::fetch(
        HttpRequest::new(Method::Post, format!("{OAUTH}/device/code"))
            .header("Accept", "application/json")
            .timeout_ms(TIMEOUT_MS)
            .body_form(&pairs),
    ).await?;
    if !response.is_success() {
        return Err(YandexError::Status(response.status, response.text()));
    }
    let body = response.json::<Value>()?;
    let code = YandexDeviceCode {
        device_code: body["device_code"].as_str().unwrap_or_default().to_owned(),
        user_code: body["user_code"].as_str().unwrap_or_default().to_owned(),
        verification_url: body["verification_url"].as_str().unwrap_or("https://oauth.yandex.ru/device").to_owned(),
        interval: body["interval"].as_u64().unwrap_or(5).max(1),
        expires_in: body["expires_in"].as_u64().unwrap_or(300),
    };
    if code.device_code.is_empty() || code.user_code.is_empty() || code.expires_in == 0 {
        return Err(YandexError::InvalidResponse("OAuth device/code returned an incomplete response".into()));
    }
    Ok(code)
}

/// Polls the device grant. A pending result is not an error: the user has not confirmed the code yet.
pub async fn device_auth_poll<E: Env>(device_code: &str) -> Result<YandexDeviceAuthPoll, YandexError> {
    let device_code = device_code.trim();
    if device_code.is_empty() {
        return Err(YandexError::InvalidResponse("OAuth device code is empty".into()));
    }
    let pairs = [
        ("grant_type", "device_code"),
        ("code", device_code),
        ("client_id", MUSIC_OAUTH_CLIENT_ID),
        ("client_secret", MUSIC_OAUTH_CLIENT_SECRET),
    ];
    let response = E::fetch(
        HttpRequest::new(Method::Post, format!("{OAUTH}/token"))
            .header("Accept", "application/json")
            .timeout_ms(TIMEOUT_MS)
            .body_form(&pairs),
    ).await?;
    let body = response.json::<Value>()?;
    if response.is_success() {
        let access_token = body["access_token"].as_str().unwrap_or_default().to_owned();
        if access_token.is_empty() {
            return Err(YandexError::InvalidResponse("OAuth token response contained no access_token".into()));
        }
        return Ok(YandexDeviceAuthPoll { pending: false, access_token });
    }
    match body["error"].as_str().unwrap_or_default() {
        "authorization_pending" | "slow_down" => Ok(YandexDeviceAuthPoll { pending: true, access_token: String::new() }),
        "expired_token" => Err(YandexError::InvalidResponse("Yandex authorization code expired; start again".into())),
        "access_denied" => Err(YandexError::InvalidResponse("Yandex authorization was denied".into())),
        _ => Err(YandexError::Status(response.status, body.to_string())),
    }
}

pub async fn sign_in<E: Env>(access_token: &str) -> Result<YandexAccount, YandexError> {
    let access_token = access_token.trim();
    if access_token.is_empty() { return Err(YandexError::NotAuthenticated); }
    let response = get::<E>("/account/status", access_token).await?;
    let account = &response["result"]["account"];
    let uid = value_id(&account["uid"]);
    if uid.is_empty() {
        return Err(YandexError::InvalidResponse("account/status returned no account uid".into()));
    }
    let result = YandexAccount {
        uid,
        login: account["login"].as_str().unwrap_or_default().to_owned(),
        display_name: account["displayName"].as_str().unwrap_or_default().to_owned(),
    };
    *TOKEN.lock().unwrap_or_else(|e| e.into_inner()) = Some(access_token.to_owned());
    *USER_ID.lock().unwrap_or_else(|e| e.into_inner()) = Some(result.uid.clone());
    Ok(result)
}

pub async fn liked_tracks<E: Env>() -> Result<YandexSearchResults, YandexError> {
    let ids = liked_track_ids::<E>().await?;
    let mut tracks = Vec::new();
    for chunk in ids.chunks(50) {
        let pairs: Vec<(&str, &str)> = chunk.iter().map(|id| ("track-ids", id.as_str())).collect();
        let access_token = token()?;
        let response = E::fetch(
            HttpRequest::new(Method::Post, format!("{API}/tracks"))
                .header("Authorization", format!("OAuth {access_token}"))
                .header("X-Yandex-Music-Client", CLIENT)
                .header("Accept", "application/json")
                .timeout_ms(TIMEOUT_MS)
                .body_form(&pairs),
        ).await?;
        if !response.is_success() {
            if response.status == 401 { return Err(YandexError::NotAuthenticated); }
            return Err(YandexError::Status(response.status, response.text()));
        }
        let payload = response.json::<Value>()?;
        if let Some(items) = payload["result"].as_array() {
            tracks.extend(items.iter().filter_map(map_track));
        }
    }
    Ok(YandexSearchResults { tracks })
}

pub async fn liked_track_ids<E: Env>() -> Result<Vec<String>, YandexError> {
    let access_token = token()?;
    let user_id = USER_ID.lock().unwrap_or_else(|e| e.into_inner()).clone()
        .ok_or(YandexError::NotAuthenticated)?;
    let response = get::<E>(&format!("/users/{}/likes/tracks", urlencoding::encode(&user_id)), &access_token).await?;
    liked_track_ids_from_response(&response)
}

pub fn sign_out() {
    *TOKEN.lock().unwrap_or_else(|e| e.into_inner()) = None;
    *USER_ID.lock().unwrap_or_else(|e| e.into_inner()) = None;
}

/// Add or remove a track from the authenticated account's liked tracks.
pub async fn like<E: Env>(track_id: &str, liked: bool) -> Result<(), YandexError> {
    let access_token = token()?;
    let user_id = USER_ID.lock().unwrap_or_else(|e| e.into_inner()).clone()
        .ok_or(YandexError::NotAuthenticated)?;
    let action = if liked { "add-multiple" } else { "remove" };
    let response = E::fetch(
        HttpRequest::new(Method::Post, format!("{API}/users/{}/likes/tracks/{action}", urlencoding::encode(&user_id)))
            .header("Authorization", format!("OAuth {access_token}"))
            .header("X-Yandex-Music-Client", CLIENT)
            .header("Accept", "application/json")
            .timeout_ms(TIMEOUT_MS)
            .body_form(&[("track-ids", track_id)]),
    ).await?;
    if !response.is_success() {
        if response.status == 401 { return Err(YandexError::NotAuthenticated); }
        return Err(YandexError::Status(response.status, response.text()));
    }
    Ok(())
}

fn new_release_album_ids(response: &Value) -> Result<Vec<String>, YandexError> {
    let ids = response["result"]["newReleases"].as_array()
        .ok_or_else(|| YandexError::InvalidResponse("new-releases landing contained no album ids".into()))?;
    Ok(ids.iter().map(value_id).filter(|id| !id.is_empty()).collect())
}

fn album_tracks_from_response(response: &Value) -> Vec<YandexTrack> {
    response["result"]["volumes"].as_array().into_iter().flatten()
        .filter_map(Value::as_array).flatten().filter_map(map_track).collect()
}

/// The account-aware new-releases shelf from Yandex Music's landing page.
/// Album ids are expanded through /albums/{id}/with-tracks so the result can be played as a mix.
pub async fn new_releases<E: Env>() -> Result<YandexSearchResults, YandexError> {
    let access_token = token()?;
    let landing = get::<E>("/landing3/new-releases", &access_token).await?;
    let album_ids = new_release_album_ids(&landing)?;
    let mut tracks = Vec::new();
    let mut seen = std::collections::HashSet::new();

    // Keep the Home request bounded. Each album expansion is a separate API request and a
    // partial shelf is still useful if one release disappears or is unavailable.
    for id in album_ids.iter().take(4) {
        let album = match get::<E>(&format!("/albums/{}/with-tracks", urlencoding::encode(id)), &access_token).await {
            Ok(album) => album,
            Err(YandexError::NotAuthenticated) => return Err(YandexError::NotAuthenticated),
            Err(_) => continue,
        };
        for track in album_tracks_from_response(&album) {
            if seen.insert(track.id.clone()) {
                tracks.push(track);
            }
        }
    }
    Ok(YandexSearchResults { tracks })
}

pub async fn search<E: Env>(query: &str) -> Result<YandexSearchResults, YandexError> {
    let access_token = token()?;
    let mut params = form_urlencoded::Serializer::new(String::new());
    params.append_pair("text", query);
    params.append_pair("type", "track");
    params.append_pair("page", "0");
    params.append_pair("nocorrect", "false");
    let response = get::<E>(&format!("/search?{}", params.finish()), &access_token).await?;
    let tracks = response["result"]["tracks"]["results"].as_array().into_iter().flatten()
        .filter_map(map_track).collect();
    Ok(YandexSearchResults { tracks })
}

fn similar_tracks_from_response(response: &Value) -> Result<YandexSearchResults, YandexError> {
    let tracks = response["result"]["similarTracks"]
        .as_array()
        .ok_or_else(|| YandexError::InvalidResponse("similar-tracks response contained no similarTracks array".into()))?
        .iter()
        .filter_map(map_track)
        .collect();
    Ok(YandexSearchResults { tracks })
}

/// Track-based recommendations from Yandex Music's documented-by-community web API.
///
/// Endpoint verified in the Yandex Music API schema and existing clients:
/// GET /tracks/{trackId}/similar. This is intentionally separate from the personalized
/// rotor station: the provider contract asks for recommendations around a concrete seed.
pub async fn similar<E: Env>(id: &str) -> Result<YandexSearchResults, YandexError> {
    let access_token = token()?;
    let response = get::<E>(
        &format!("/tracks/{}/similar", urlencoding::encode(id)),
        &access_token,
    ).await?;
    similar_tracks_from_response(&response)
}

pub async fn track<E: Env>(id: &str) -> Result<YandexTrack, YandexError> {
    let access_token = token()?;
    let response = get::<E>(&format!("/tracks/{}", urlencoding::encode(id)), &access_token).await?;
    let result = response["result"].as_array().and_then(|items| items.first())
        .or_else(|| response["result"].as_object().map(|_| &response["result"]))
        .ok_or_else(|| YandexError::InvalidResponse("track response contained no track".into()))?;
    map_track(result).ok_or_else(|| YandexError::InvalidResponse("track response had no id or title".into()))
}

fn file_info_signature(track_id: &str, timestamp: u64) -> String {
    let message = format!("{timestamp}{track_id}hqmp3aacraw");
    let mut mac = Hmac::<Sha256>::new_from_slice(SIGN_KEY).expect("HMAC accepts every key size");
    mac.update(message.as_bytes());
    let mut encoded = base64::engine::general_purpose::STANDARD.encode(mac.finalize().into_bytes());
    encoded.pop();
    encoded
}

pub async fn stream<E: Env>(id: &str) -> Result<YandexStream, YandexError> {
    let access_token = token()?;
    let timestamp = (E::now_ms() / 1000).max(0) as u64;
    let signature = file_info_signature(id, timestamp);
    let mut params = form_urlencoded::Serializer::new(String::new());
    params.append_pair("ts", &timestamp.to_string());
    params.append_pair("trackId", id);
    params.append_pair("quality", "hq");
    params.append_pair("codecs", "mp3,aac");
    params.append_pair("transports", "raw");
    params.append_pair("sign", &signature);
    let response = get::<E>(&format!("/get-file-info?{}", params.finish()), &access_token).await?;
    let info = response["result"]["fileInfo"].as_object()
        .map(|_| &response["result"]["fileInfo"])
        .unwrap_or(&response["result"]);
    let url = info["urls"].as_array().and_then(|urls| urls.first()).and_then(Value::as_str)
        .or_else(|| info["url"].as_str())
        .filter(|url| url.starts_with("https://"))
        .ok_or_else(|| YandexError::InvalidResponse("file-info response contained no HTTPS audio URL".into()))?
        .to_owned();
    let codec = info["codec"].as_str().unwrap_or("mp3");
    let mime_type = if codec.contains("aac") { "audio/mp4" } else { "audio/mpeg" }.to_owned();
    Ok(YandexStream {
        url,
        expires_at_ms: E::now_ms().max(0) as u64 + STREAM_TTL_MS,
        mime_type,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn similar_tracks_are_mapped_from_the_verified_response_shape() {
        let response = json!({"result":{"similarTracks":[
            {"id":123,"title":"Related","artists":[{"id":7,"name":"Artist"}],"albums":[{"id":9,"title":"Album"}]}
        ]}});
        let tracks = similar_tracks_from_response(&response).unwrap().tracks;
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].id, "123");
        assert_eq!(tracks[0].title, "Related");
    }

    #[test]
    fn malformed_similar_tracks_response_is_not_treated_as_an_empty_success() {
        let response = json!({"result":{}});
        assert!(matches!(similar_tracks_from_response(&response), Err(YandexError::InvalidResponse(_))));
    }

    #[test]
    fn new_release_landing_keeps_only_valid_album_ids() {
        let response = json!({"result": {"newReleases": [123, "456", null, ""]}});
        assert_eq!(new_release_album_ids(&response).unwrap(), vec!["123", "456"]);
    }

    #[test]
    fn new_release_album_tracks_are_flattened_and_mapped() {
        let response = json!({"result": {"volumes": [[
            {"id": 12, "title": "New track", "artists": [{"name": "Artist"}], "albums": [{"id": 34, "title": "New album"}]}
        ], []]}});
        let tracks = album_tracks_from_response(&response);
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].id, "12");
        assert_eq!(tracks[0].title, "New track");
        assert_eq!(tracks[0].album_id, "34");
    }

    #[test]
    fn track_mapping_keeps_yandex_identity_and_metadata() {
        let value = json!({
            "id": 12345,
            "title": "Test track",
            "durationMs": 180000,
            "coverUri": "avatars.yandex.net/get-music-content/abc/%%",
            "artists": [{"id": 42, "name": "Artist"}],
            "albums": [{"id": 99, "title": "Album"}],
            "available": true
        });
        let track = map_track(&value).unwrap();
        assert_eq!(track.id, "12345");
        assert_eq!(track.title, "Test track");
        assert_eq!(track.artists[0].name, "Artist");
        assert_eq!(track.album_id, "99");
        assert_eq!(track.cover_url, "https://avatars.yandex.net/get-music-content/abc/400x400");
    }

    #[test]
    fn liked_track_ids_keep_album_identity_and_skip_empty_ids() {
        let response = json!({
            "result": { "library": { "tracks": [
                { "id": 123, "albumId": 456 },
                { "id": "789", "albumId": 0 },
                { "id": "" }
            ]}}
        });
        assert_eq!(
            liked_track_ids_from_response(&response).unwrap(),
            vec!["123:456".to_string(), "789".to_string()]
        );
    }

    #[test]
    fn malformed_liked_library_is_reported() {
        assert!(matches!(
            liked_track_ids_from_response(&json!({"result": {}})),
            Err(YandexError::InvalidResponse(_))
        ));
    }

    #[test]
    fn signature_is_stable_for_the_same_timestamp() {
        assert_eq!(file_info_signature("12345", 1_700_000_000), file_info_signature("12345", 1_700_000_000));
        assert!(!file_info_signature("12345", 1_700_000_000).is_empty());
    }
}
