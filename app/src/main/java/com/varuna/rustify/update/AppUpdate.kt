package com.varuna.rustify.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * In-app update checker.
 *
 * Queries GitHub `releases/latest` for the public Rustify repo, compares the release tag against the
 * installed [BuildConfig.versionName-equivalent], and (if newer) surfaces the release changelog plus a
 * one-tap download+install of the APK that matches the device ABI. No new SDK/library: OkHttp (already a
 * dependency) + org.json (platform). Falls back to opening the GitHub release page when no matching APK
 * asset exists or the device ABI is unknown.
 */
object AppUpdate {

    const val OWNER = "Kolya-YT"
    const val REPO = "Rustify-RU"
    const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases/latest"
    private const val LATEST_API = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    // Newest-first list of releases, used to build a cumulative changelog covering every version
    // between the installed one and the latest (not just the newest release's notes).
    private const val RELEASES_API = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=30"

    /** Parsed, device-relevant view of the latest GitHub release. */
    data class UpdateInfo(
        val tag: String,            // e.g. "v2.11.4-beta"
        val versionName: String,    // e.g. "2.11.4" (numeric core, for display)
        val title: String,          // release name (falls back to tag)
        val body: String,           // markdown changelog
        val htmlUrl: String,        // release page (fallback / "open in browser")
        val apkUrl: String?,        // browser_download_url of the ABI-matched APK (null → no direct install)
        val apkName: String?,       // asset file name (used for the cached file)
        val apkSize: Long,          // bytes (0 if unknown)
        val checksumUrl: String?    // SHA256SUMS asset from the same release
    )

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Numeric [major, minor, patch] parsed from any version-ish string ("v2.11.4-beta", "2.11.4b"). */
    private fun parseVersion(s: String): List<Int> {
        val m = Regex("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").find(s) ?: return emptyList()
        val patch = m.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: "0"
        return listOf(m.groupValues[1].toInt(), m.groupValues[2].toInt(), patch.toInt())
    }

    /**
     * Orderable key for a version string, so releases sort by number rather than alphabetically
     * ("2.12.9" sorts *above* "2.12.10" as text). Unparseable versions sort last.
     */
    private fun buildNumber(s: String): Int =
        Regex("(?:^|[-+])build[._-]?(\\d+)", RegexOption.IGNORE_CASE)
            .find(s)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun versionKey(s: String): Long {
        val v = parseVersion(s)
        if (v.isEmpty()) return -1L
        return v.getOrElse(0) { 0 } * 1_000_000_000L +
            v.getOrElse(1) { 0 } * 1_000_000L +
            v.getOrElse(2) { 0 } * 1_000L + buildNumber(s)
    }

    /** Compare semantic version and Rustify build suffix (v5.8.3b-build.17). */
    fun isNewer(latest: String, current: String): Boolean {
        val a = parseVersion(latest)
        val b = parseVersion(current)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return buildNumber(latest) > buildNumber(current)
    }

    private fun installedVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: ""

    /**
     * Legacy APKs shipped with a constant versionName/versionCode, so their PackageManager metadata
     * cannot distinguish build.17 from build.18. GitHub exposes the SHA-256 of each release asset;
     * compare the installed base APK bytes with the matching ABI asset before showing an update.
     */
    private fun installedApkSha256(context: Context): String? = runCatching {
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        val file = File(info.sourceDir)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    internal fun sameInstalledAsset(installedSha256: String?, assetDigest: String?): Boolean {
        if (installedSha256.isNullOrBlank() || assetDigest.isNullOrBlank()) return false
        val normalized = assetDigest.removePrefix("sha256:").lowercase()
        return normalized.matches(Regex("[a-f0-9]{64}")) && installedSha256.equals(normalized, ignoreCase = true)
    }

    /** Pick the release APK asset that matches this device's primary ABI. */
    private fun matchApkAsset(assets: List<JSONObject>): JSONObject? {
        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        val apks = assets.filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        for (abi in abis) {
            apks.firstOrNull { it.optString("name").contains(abi, ignoreCase = true) }?.let { return it }
        }
        // Single universal APK with no ABI in the name.
        return apks.firstOrNull { a ->
            val n = a.optString("name").lowercase()
            listOf("arm64-v8a", "armeabi", "x86_64", "x86").none { n.contains(it) }
        }
    }

    /** GET [url] as JSON text, throwing on a non-2xx response. */
    private fun getJson(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Rustify-Updater")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("GitHub HTTP ${resp.code}")
            return resp.body.string()
        }
    }

    /** Releases newest-first. Unlike `releases/latest`, this also includes pre-releases. */
    private fun fetchReleases(): List<JSONObject> {
        val arr = org.json.JSONArray(getJson(RELEASES_API))
        return (0 until arr.length())
            .map { arr.getJSONObject(it) }
            .filter { !it.optBoolean("draft", false) && it.optString("tag_name").isNotBlank() }
    }

    /**
     * Join the notes of every release the user is missing into one changelog, newest first, so the
     * dialog shows everything between the installed version and the latest — not just the newest
     * release. A single missed release is rendered as-is, with no redundant header.
     */
    private fun buildCumulativeBody(releases: List<JSONObject>): String {
        if (releases.size == 1) return releases[0].optString("body").trim()
        return releases.joinToString("\n\n\n") { r ->
            val heading = r.optString("name").ifBlank { r.optString("tag_name") }
            val body = r.optString("body").trim()
            if (body.isBlank()) "## $heading" else "## $heading\n\n$body"
        }.trim()
    }

    /**
     * Fetch the newest release and return [UpdateInfo] if it is newer than the installed build, or
     * `null` when up to date. The changelog covers every release between the installed version and
     * the newest one. Throws on network/parse failure (callers decide how loud to be).
     */
    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val installed = installedVersion(context)

        // Both endpoints, merged — neither is trustworthy on its own:
        //
        //  - `releases` is the only one that lists pre-releases and the only one that can produce a
        //    cumulative changelog, but GitHub serves it from an index that can lag or drop entries.
        //    It really happened: for a full day the list returned 20 releases topping out at
        //    v2.12.9-beta while v2.12.10-beta was published and public, so an updater reading only
        //    the list told everyone on 2.12.9 they were up to date.
        //  - `releases/latest` always has the newest published release, but hides pre-releases and
        //    carries only its own notes.
        //
        // Taking the union and sorting by version number (not by the order GitHub returns, and not
        // as text — "2.12.9" sorts above "2.12.10" alphabetically) means either source alone is
        // enough to notice a new build. Only a failure of *both* is an error.
        val listed = runCatching { fetchReleases() }.getOrDefault(emptyList())
        val newest = runCatching { JSONObject(getJson(LATEST_API)) }
            .getOrNull()?.takeIf { it.optString("tag_name").isNotBlank() }
        if (listed.isEmpty() && newest == null) error("Could not reach the GitHub releases API")

        val releases = (listOfNotNull(newest) + listed)
            .distinctBy { it.optString("tag_name") }
            .sortedByDescending { versionKey(it.optString("tag_name")) }

        // Exact asset identity is authoritative for legacy installations whose old versionCode
        // and versionName omitted the build suffix. This prevents a false update prompt on every
        // launch when the user already has the newest APK installed.
        val installedDigest = installedApkSha256(context)
        val latestDeviceAssetDigest = releases.firstNotNullOfOrNull { release ->
            val assets = release.optJSONArray("assets") ?: return@firstNotNullOfOrNull null
            val assetList = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            val matching = matchApkAsset(assetList) ?: return@firstNotNullOfOrNull null
            matching.optString("digest").takeIf { it.isNotBlank() }
        }
        if (sameInstalledAsset(installedDigest, latestDeviceAssetDigest)) return@withContext null

        val missed = releases.filter { isNewer(it.optString("tag_name"), installed) }
        if (missed.isEmpty()) return@withContext null

        val latest = missed.first()
        val tag = latest.optString("tag_name")

        val assetsArr = latest.optJSONArray("assets")
        val assets = ArrayList<JSONObject>()
        if (assetsArr != null) for (i in 0 until assetsArr.length()) assets.add(assetsArr.getJSONObject(i))
        val apk = matchApkAsset(assets)
        val checksumManifest = assets.firstOrNull { it.optString("name").equals("SHA256SUMS", ignoreCase = true) }

        UpdateInfo(
            tag = tag,
            versionName = parseVersion(tag).joinToString(".").ifEmpty { tag },
            title = latest.optString("name").ifBlank { tag },
            body = buildCumulativeBody(missed),
            htmlUrl = latest.optString("html_url").ifBlank { RELEASES_PAGE },
            apkUrl = apk?.optString("browser_download_url")?.takeIf { it.isNotBlank() },
            apkName = apk?.optString("name")?.takeIf { it.isNotBlank() },
            apkSize = apk?.optLong("size") ?: 0L,
            checksumUrl = checksumManifest?.optString("browser_download_url")?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Download the release APK into `cacheDir/updates/`, reporting progress in [0f, 1f] via
     * [onProgress] (best-effort; unknown length reports -1f). Returns the downloaded file.
     */
    /** Parse one GNU sha256sum entry, requiring one exact, safe basename match. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(fileName.isNotBlank() && File(fileName).name == fileName) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("*").trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

    private const val MAX_MANIFEST_BYTES = 2L * 1024L * 1024L
    private fun getText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "Rustify-Updater").build()
        client.newCall(request).execute().use { response ->
            require(isTrustedDownloadUrl(response.request.url.toString())) { "Untrusted redirected checksum URL" }
            if (!response.isSuccessful) error("Checksum manifest HTTP ${response.code}")
            val bytes = response.body.byteStream().use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_MANIFEST_BYTES) { "Checksum manifest is too large" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        }
    }

    internal fun commitVerifiedApk(temporary: File, verified: File) {
        require(temporary.parentFile == verified.parentFile) { "APK files must share a directory" }
        val directory = verified.parentFile ?: error("APK target has no parent directory")
        val backup = if (verified.exists()) File.createTempFile("rustify-apk-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !verified.renameTo(backup))) {
            error("Cannot preserve previous verified APK")
        }
        if (!temporary.renameTo(verified)) {
            if (backup != null && !backup.renameTo(verified)) {
                error("Could not finalize APK and could not restore previous verified APK: " + backup.absolutePath)
            }
            error("Could not finalize verified APK")
        }
        backup?.delete()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Download to a temporary file; only return it after SHA-256 verification succeeds. */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val url = info.apkUrl ?: error("No APK asset for this device")
            require(isTrustedDownloadUrl(url)) { "Untrusted APK download URL" }
            val name = info.apkName ?: error("APK asset has no file name")
            require(name.endsWith(".apk", ignoreCase = true) && File(name).name == name) { "Invalid APK asset name" }
            val manifestUrl = info.checksumUrl ?: error("This release has no SHA256SUMS manifest")
            require(isTrustedDownloadUrl(manifestUrl)) { "Untrusted checksum manifest URL" }
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            require(dir.isDirectory) { "Cannot create update cache" }
            // Keep any previously verified APK until its replacement passes checksum verification.
            val temporary = File.createTempFile("rustify-apk-", ".part", dir)
            val verified = File(dir, name)
            try {
                val expected = expectedSha256(getText(manifestUrl), name)
                val request = Request.Builder().url(url).header("User-Agent", "Rustify-Updater").build()
                client.newCall(request).execute().use { response ->
                    require(isTrustedDownloadUrl(response.request.url.toString())) { "Untrusted redirected APK URL" }
                    if (!response.isSuccessful) error("Download HTTP ${response.code}")
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize.takeIf { it > 0 } ?: -1L
                    require(total <= MAX_APK_BYTES || total < 0) { "APK exceeds the maximum allowed size" }
                    body.byteStream().use { input ->
                        temporary.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var downloaded = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                downloaded += count
                                require(downloaded <= MAX_APK_BYTES) { "APK exceeds the maximum allowed size" }
                                output.write(buffer, 0, count)
                                if (total > 0) onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f)) else onProgress(-1f)
                            }
                        }
                    }
                }
                require(sha256(temporary) == expected) { "APK SHA-256 verification failed" }
                commitVerifiedApk(temporary, verified)
                verified
            } catch (error: Exception) {
                temporary.delete()
                // A failed download or checksum must never remove a previously verified APK.
                throw error
            }
        }

    private const val MAX_APK_BYTES = 1024L * 1024L * 1024L
    /** An app able to handle a package-archive VIEW intent (system installer, Install With Options, SAI…). */
    data class Installer(val label: String, val packageName: String, val activityName: String)

    private fun installIntent(uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun apkUri(context: Context, apk: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)

    /**
     * Every app that can install [apk] (system PackageInstaller + any Shizuku/adb-based installer such as
     * "Install With Options" or SAI). Requires the package-archive `<queries>` entry on Android 11+.
     */
    fun listInstallers(context: Context, apk: File): List<Installer> {
        val pm = context.packageManager
        val intent = installIntent(apkUri(context, apk))
        return runCatching {
            pm.queryIntentActivities(intent, 0)
                .mapNotNull { ri ->
                    val ai = ri.activityInfo ?: return@mapNotNull null
                    Installer(ri.loadLabel(pm).toString(), ai.packageName, ai.name)
                }
                // Stable order, and never list ourselves.
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
        }.getOrDefault(emptyList())
    }

    /** Install [apk] with a specific installer (chosen in-app). Grants it read access to the content URI. */
    fun installWith(context: Context, apk: File, installer: Installer) {
        val uri = apkUri(context, apk)
        runCatching {
            context.grantUriPermission(installer.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val intent = installIntent(uri).setPackage(installer.packageName)
        context.startActivity(intent)
    }

    /** True when the OS will let us launch a package-install intent without a detour to Settings. */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Send the user to the per-app "install unknown apps" screen. */
    fun requestInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData("package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * Fire the system package installer for [apk]. Uses a chooser so the user can pick the stock
     * "Package installer" or any other installer they have (e.g. a Shizuku-based "Install with options").
     */
    fun install(context: Context, apk: File) {
        val view = installIntent(apkUri(context, apk))
        val chooser = Intent.createChooser(view, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /** Open the release page in a browser (fallback when no direct-install APK is available). */
    fun openReleasePage(context: Context, info: UpdateInfo) {
        val intent = Intent(Intent.ACTION_VIEW, info.htmlUrl.toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
