// sharedUi/src/desktopMain/kotlin/com/varuna/rustify/ui/DesktopUpdate.kt
package com.varuna.rustify.ui

import com.varuna.rustify.platform.AppDirs
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * The phone's update check (`app/.../update/AppUpdate.kt`) for the desktop: the same two GitHub
 * endpoints, merged for the same reason, and the same numeric comparison. What differs is the end:
 * a verified package can be staged in the app cache; installation remains a separate,
 * platform-specific operation. The dialog also links to the release page.
 * (`Rustify-<version>-<os>-<arch>.msi`, `rustify-<version>-linux-x86_64.deb`, …).
 *
 * A release counts only if it carries a package for this computer: the APKs are often published on
 * their own, and "update available" with nothing to install would be noise.
 */
object DesktopUpdate {
    const val OWNER = "Kolya-YT"
    const val REPO = "Rustify-RU"
    const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases/latest"
    private const val LATEST_API = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val RELEASES_API = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=30"

    /** A published release, as much of it as the check reads. */
    data class Release(
        val tag: String,
        val title: String,
        val body: String,
        val htmlUrl: String,
        val assets: List<String>,
        val assetDetails: List<ReleaseAsset> = emptyList(),
    )

    data class ReleaseAsset(val name: String, val downloadUrl: String, val size: Long, val digest: String? = null)

    /** A newer release with a package for this computer. */
    data class UpdateInfo(
        val tag: String,
        val title: String,
        /** Every missed release's notes, newest first. */
        val body: String,
        val htmlUrl: String,
        /** The file to download from the page, for this system and architecture. */
        val asset: String?,
        val downloadUrl: String? = null,
        val assetSize: Long = 0L,
        val checksumUrl: String? = null,
        val checksumDigest: String? = null,
    )

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * The newest release past [installed] with a package for this computer, or `null` when there is
     * none. An unknown [installed] (a run from Gradle) answers the newest release there is. Throws
     * when neither endpoint answers.
     */
    suspend fun check(installed: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val listed = runCatching { JSONArray(getJson(RELEASES_API)).let { array -> (0 until array.length()).map { array.getJSONObject(it) } } }
            .getOrDefault(emptyList())
        val newest = runCatching { JSONObject(getJson(LATEST_API)) }.getOrNull()
        if (listed.isEmpty() && newest == null) error("Could not reach the GitHub releases API")
        val releases = (listOfNotNull(newest) + listed).mapNotNull { release(it) }
        pick(releases, installed, platformName(), packagePreference())
    }

    private fun getJson(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Rustify-Updater")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("GitHub HTTP ${response.code}")
            val bytes = response.body.byteStream().use { it.readNBytes((MAX_MANIFEST_BYTES + 1).toInt()) }
            require(bytes.size <= MAX_MANIFEST_BYTES) { "Checksum manifest is too large" }
            return bytes.toString(Charsets.UTF_8)
        }
    }

    private fun release(json: JSONObject): Release? {
        if (json.optBoolean("draft", false)) return null
        val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val assets = json.optJSONArray("assets")
        return Release(
            tag = tag,
            title = json.optString("name").ifBlank { tag },
            body = json.optString("body").trim(),
            htmlUrl = json.optString("html_url").ifBlank { RELEASES_PAGE },
            assets = if (assets == null) emptyList() else (0 until assets.length()).mapNotNull {
                assets.optJSONObject(it)?.optString("name")?.takeIf { name -> name.isNotBlank() }
            },
            assetDetails = if (assets == null) emptyList() else (0 until assets.length()).mapNotNull { index ->
                val item = assets.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val url = item.optString("browser_download_url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ReleaseAsset(name, url, item.optLong("size"), normalizeDigest(item.optString("digest").takeIf { it.isNotBlank() }))
            },
        )
    }

    /**
     * The decision, apart from the network: [releases] in any order and with repeats, [platform] as
     * the workflow names it (`windows-x86_64`; `null` when this computer has no name there, and then
     * any release counts), [preference] the package endings in the order to offer them.
     */
    fun pick(releases: List<Release>, installed: String, platform: String?, preference: List<String>): UpdateInfo? {
        val sorted = releases.distinctBy { it.tag }.sortedByDescending { versionKey(it.tag) }
        val missed = if (parseVersion(installed).isEmpty()) sorted.take(1) else sorted.filter { isNewer(it.tag, installed) }
        val latest = missed.firstOrNull { platform == null || packageFor(it.assets, platform, preference) != null } ?: return null
        val notes = missed.dropWhile { it !== latest }
        return UpdateInfo(
            tag = latest.tag,
            title = latest.title,
            body = if (notes.size == 1) latest.body else notes.joinToString("\n\n\n") { r ->
                if (r.body.isBlank()) "## ${r.title}" else "## ${r.title}\n\n${r.body}"
            }.trim(),
            htmlUrl = latest.htmlUrl,
            asset = platform?.let { packageFor(latest.assets, it, preference) },
            downloadUrl = platform?.let { packageFor(latest.assets, it, preference) }?.let { name ->
                latest.assetDetails.firstOrNull { it.name == name }?.downloadUrl
            },
            assetSize = platform?.let { packageFor(latest.assets, it, preference) }?.let { name ->
                latest.assetDetails.firstOrNull { it.name == name }?.size
            } ?: 0L,
            checksumUrl = latest.assetDetails.firstOrNull { it.name.equals("SHA256SUMS", true) }?.downloadUrl,
            checksumDigest = platform?.let { packageFor(latest.assets, it, preference) }?.let { name ->
                latest.assetDetails.firstOrNull { it.name == name }?.digest
            },
        )
    }

    /** This computer as the release workflow names it, or `null` when it builds nothing for it. */
    fun platformName(
        osName: String = System.getProperty("os.name").orEmpty(),
        osArch: String = System.getProperty("os.arch").orEmpty(),
    ): String? {
        val os = osName.lowercase()
        val arm = osArch.lowercase().let { it == "aarch64" || it == "arm64" }
        val x64 = osArch.lowercase().let { it == "amd64" || it == "x86_64" || it == "x64" }
        return when {
            os.contains("win") -> if (x64) "windows-x86_64" else null
            os.contains("mac") -> if (arm) "macos-arm64" else if (x64) "macos-x86_64" else null
            os.contains("linux") -> if (arm) "linux-aarch64" else if (x64) "linux-x86_64" else null
            else -> null
        }
    }

    /** How this copy was installed, as the package endings to offer, best first. */
    private fun packagePreference(): List<String> {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val portable = listOf("-portable.zip", "-portable.tar.gz")
        return when {
            AppDirs.portable -> portable
            os.contains("win") -> listOf(".msi", "-setup.exe")
            os.contains("mac") -> listOf(".dmg")
            !System.getenv("APPIMAGE").isNullOrBlank() -> listOf(".AppImage")
            // A system with rpm and no dpkg (Fedora, openSUSE) installed the .rpm.
            !File("/usr/bin/dpkg").exists() && File("/usr/bin/rpm").exists() -> listOf(".rpm", ".AppImage")
            else -> listOf(".deb", ".rpm", ".AppImage")
        }
    }

    /** The package in [assets] for [platform], the first ending of [preference] that has one. */
    fun packageFor(assets: List<String>, platform: String, preference: List<String>): String? {
        val mine = assets.filter { it.contains("-$platform.") || it.contains("-$platform-") }
        return preference.firstNotNullOfOrNull { ending -> mine.firstOrNull { it.endsWith(ending, ignoreCase = true) } }
    }

    /** `[major, minor, patch]` from "v5.0.0b", "v2.11.4-beta" or "5.1"; empty when there is no number. */
    fun parseVersion(s: String): List<Int> {
        val start = s.indexOfFirst { it.isDigit() }
        if (start < 0) return emptyList()
        val parts = s.substring(start).takeWhile { it.isDigit() || it == '.' }.split('.').filter { it.isNotEmpty() }.take(3)
        if (parts.size < 2) return emptyList()
        val numbers = parts.map { it.toIntOrNull() ?: return emptyList() }
        return numbers + List(3 - numbers.size) { 0 }
    }

    private fun versionKey(s: String): Long {
        val v = parseVersion(s)
        if (v.isEmpty()) return -1L
        return v[0] * 1_000_000L + v[1] * 1_000L + v[2]
    }

    /** True when [latest] is strictly greater than [current], number by number. */
    fun isNewer(latest: String, current: String): Boolean {
        val a = parseVersion(latest)
        val b = parseVersion(current)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /**
     * Download a desktop package into a staging directory and return it only after SHA-256
     * verification. Installation is deliberately separate and remains OS/package-manager specific.
     */
    suspend fun downloadVerified(
        info: UpdateInfo,
        directory: File,
        onProgress: (Float) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val name = info.asset ?: error("No desktop package selected")
        require(isSafeAssetName(name)) { "Invalid update asset name" }
        val url = info.downloadUrl ?: error("Release asset has no download URL")
        require(isTrustedDownloadUrl(url)) { "Untrusted release download URL" }
        val expected = info.checksumDigest ?: run {
            val manifestUrl = info.checksumUrl ?: error("Release has no checksum manifest")
            require(isTrustedDownloadUrl(manifestUrl)) { "Untrusted checksum manifest URL" }
            expectedSha256(getText(manifestUrl), name)
        }
        require(expected.matches(Regex("[a-f0-9]{64}"))) { "Invalid expected SHA-256" }
        require(directory.exists() || directory.mkdirs()) { "Cannot create update staging directory" }
        require(directory.isDirectory) { "Update staging path is not a directory" }
        val temporary = File.createTempFile("rustify-update-", ".part", directory)
        val target = File(directory, name)
        try {
            val request = Request.Builder().url(url).header("User-Agent", "Rustify-Updater").build()
            client.newCall(request).execute().use { response ->
                require(isTrustedDownloadUrl(response.request.url.toString())) { "Untrusted redirected download URL" }
                if (!response.isSuccessful) error("Download HTTP ${response.code}")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: info.assetSize.takeIf { it > 0 } ?: -1L
                require(total <= MAX_DESKTOP_PACKAGE_BYTES || total < 0) { "Package exceeds maximum allowed size" }
                body.byteStream().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            downloaded += count
                            require(downloaded <= MAX_DESKTOP_PACKAGE_BYTES) { "Package exceeds maximum allowed size" }
                            output.write(buffer, 0, count)
                            if (total > 0) onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f)) else onProgress(-1f)
                        }
                    }
                }
            }
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            temporary.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual == expected) { "Downloaded package SHA-256 verification failed" }
            commitVerifiedFile(temporary, target)
            target
        } catch (error: Exception) {
            temporary.delete()
            // Never delete target here: it may be a valid package from an earlier successful run.
            throw error
        }
    }

    /**
     * Prepare an AppImage replacement helper. The helper waits for this process to exit,
     * atomically swaps the verified image, starts the new image, and restores the backup if
     * the new process does not stay alive. The user must explicitly quit Rustify afterwards.
     */
    fun scheduleAppImageUpdate(verifiedPackage: File, helperDirectory: File = File(AppDirs.cache, "updates")): File {
        require(verifiedPackage.isFile && verifiedPackage.extension.equals("AppImage", ignoreCase = true)) {
            "A verified AppImage package is required"
        }
        val runningImage = System.getenv("APPIMAGE")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: error("Rustify was not started from an AppImage")
        require(runningImage.isFile) { "The running AppImage could not be found" }
        require(runningImage.canonicalFile != verifiedPackage.canonicalFile) { "Update package must differ from the running image" }
        require(runningImage.canWrite() || runningImage.parentFile?.canWrite() == true) {
            "The AppImage location is not writable by this user"
        }
        require(helperDirectory.mkdirs() || helperDirectory.isDirectory) { "Cannot create updater helper directory" }
        val staged = File(helperDirectory, "rustify-next-${System.currentTimeMillis()}.AppImage")
        verifiedPackage.copyTo(staged, overwrite = false)
        require(staged.setExecutable(true, true) || staged.canExecute()) { "Cannot mark staged AppImage executable" }
        val helper = File(helperDirectory, "rustify-appimage-update-${System.currentTimeMillis()}.sh")
        val script = """
            #!/bin/sh
            set -eu
            pid="\$1"
            target=${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}{2}
            staged=${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}{3}
            backup="${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target.rustify-backup"
            attempt=0
            while kill -0 "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}pid" 2>/dev/null; do
              attempt=${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}((attempt + 1))
              [ "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}attempt" -lt 600 ] || exit 20
              sleep 1
            done
            rm -f "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}backup"
            cp -p "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target" "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}backup"
            if ! mv -f "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}staged" "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target"; then
              exit 21
            fi
            chmod u+x "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target"
            "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target" >/dev/null 2>&1 &
            new_pid=${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}!
            sleep 3
            if ! kill -0 "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}new_pid" 2>/dev/null; then
              mv -f "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}backup" "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target"
              chmod u+x "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target"
              "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}target" >/dev/null 2>&1 &
              exit 22
            fi
            rm -f "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}backup" "${'
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
}0"
        """.trimIndent() + "\n"
        helper.writeText(script)
        require(helper.setExecutable(true, true) || helper.canExecute()) { "Cannot make updater helper executable" }
        val process = ProcessBuilder("sh", helper.absolutePath, ProcessHandle.current().pid().toString(), runningImage.absolutePath, staged.absolutePath)
            .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        require(process.isAlive) { "Could not start AppImage update helper" }
        return helper
    }
    internal fun canOpenSystemInstaller(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in setOf("msi", "exe", "deb", "rpm", "dmg")

    /** Hand a verified native installer to the OS package handler without invoking a shell. */
    fun openSystemInstaller(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        require(canOpenSystemInstaller(file.name)) {
            "This package format must be installed manually from the download folder"
        }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system installer is not available"
        }
        java.awt.Desktop.getDesktop().open(file)
    }
    /** Open the staging directory in the system file manager; never execute the package. */
    fun openDownloadFolder(file: File) {
        require(file.isFile) { "Verified update package does not exist" }
        val parent = file.parentFile ?: error("Update package has no parent directory")
        require(parent.isDirectory) { "Update staging directory does not exist" }
        require(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            "The system file manager is not available"
        }
        java.awt.Desktop.getDesktop().open(parent)
    }
    /** Commit a verified temporary file without sacrificing a previous verified package. */
    internal fun commitVerifiedFile(temporary: File, target: File) {
        require(temporary.parentFile == target.parentFile) { "Update files must share a directory" }
        val directory = target.parentFile ?: error("Update target has no parent directory")
        val backup = if (target.exists()) File.createTempFile("rustify-update-previous-", ".bak", directory) else null
        if (backup != null && (!backup.delete() || !target.renameTo(backup))) {
            error("Cannot preserve previous staged package")
        }
        if (!temporary.renameTo(target)) {
            if (backup != null && !backup.renameTo(target)) {
                error("Cannot finalize package and cannot restore previous verified package: ${backup.absolutePath}")
            }
            error("Cannot finalize verified package")
        }
        backup?.delete()
    }

    private fun isSafeAssetName(value: String): Boolean =
        value.isNotBlank() && value != "." && value != ".." && value.matches(Regex("[A-Za-z0-9._+-]+"))

    private fun isTrustedDownloadUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host?.lowercase() in setOf(
            "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
        )
    }.getOrDefault(false)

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

    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_DESKTOP_PACKAGE_BYTES = 2L * 1024L * 1024L * 1024L

    /** Resolve exactly one GNU sha256sum entry for a safe asset basename. */
    internal fun expectedSha256(manifest: String, fileName: String): String {
        require(isSafeAssetName(fileName)) { "Invalid update asset name" }
        val matches = manifest.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})[ *](.+?)\\s*$").matchEntire(line) ?: return@mapNotNull null
            val listedName = match.groupValues[2].trimStart().removePrefix("./")
            if (listedName == fileName) match.groupValues[1].lowercase() else null
        }.toList()
        require(matches.size == 1) { "Checksum for $fileName is missing or duplicated" }
        return matches.single()
    }

    /** Validate and normalize a GitHub asset digest field when present. */
    internal fun normalizeDigest(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val digest = value.removePrefix("sha256:").lowercase()
        require(digest.matches(Regex("[a-f0-9]{64}"))) { "Unsupported release asset digest" }
        return digest
    }

    /** The release notes as plain text: comments gone, heading marks and emphasis dropped. */
    fun plainNotes(markdown: String): String {
        var text = markdown
        while (true) {
            val open = text.indexOf("<!--")
            if (open < 0) break
            val close = text.indexOf("-->", open + 4)
            text = if (close < 0) text.substring(0, open) else text.substring(0, open) + text.substring(close + 3)
        }
        return text.lineSequence()
            .map { line -> line.trimEnd().trimStart('#').let { if (it.length < line.trimEnd().length) it.trimStart() else it } }
            .map { it.replace("**", "").replace("`", "") }
            .joinToString("\n")
            .replace("\n\n\n", "\n\n")
            .trim()
    }
}
