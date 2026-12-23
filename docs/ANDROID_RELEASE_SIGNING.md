# Android release signing

The release workflow publishes Android APKs only when all three ABI builds are signed with the
same production keystore and pass `apksigner verify`. It intentionally has no debug-signing
fallback: a debug-signed APK cannot update an installation signed with the production key.

## Required GitHub Actions secrets

In **Settings → Secrets and variables → Actions → New repository secret**, add:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_B64` | Existing production `.jks` / `.keystore` file, Base64-encoded |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Alias of the app-signing key |
| `ANDROID_KEY_PASSWORD` | Password of that key |

Optional OAuth secrets used when building the app:

- `DEFAULT_WEB_CLIENT_ID`
- `DRIVE_APPAUTH_CLIENT_ID`
- `DRIVE_APPAUTH_CLIENT_SECRET`

## Encode the existing keystore

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\\path\\to\\release.jks")) | Set-Clipboard
```

Linux:

```bash
base64 -w 0 release.jks
```

Paste the output into `ANDROID_KEYSTORE_B64`. Do not commit the keystore or passwords to Git.

**Important:** use the exact keystore that signed the Android version already installed by users.
Creating a new key will not make APKs update over that installation. If the original signing key
is lost, Android package signing identity must be recovered through the applicable app-store
signing mechanism; a replacement key is not interchangeable.

## Release behavior

A tag push (`v*`) or a manual release workflow run builds Android (arm64-v8a, armeabi-v7a,
x86_64), Windows, Linux, and server packages. The workflow publishes a GitHub Release only after
all required builds succeed and the complete asset set is verified. Missing or invalid Android
signing secrets fail the release before publication. This does not publish to Google Play; Play
Console upload and Play App Signing require a separate integration.
