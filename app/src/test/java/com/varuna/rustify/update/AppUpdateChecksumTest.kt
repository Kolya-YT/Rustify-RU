package com.varuna.rustify.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppUpdateChecksumTest {
    private val digest = "a".repeat(64)

    @Test
    fun buildNumberIsComparedWhenSemanticVersionIsUnchanged() {
        org.junit.Assert.assertTrue(AppUpdate.isNewer("v5.8.3b-build.17", "5.8.3b"))
        org.junit.Assert.assertTrue(AppUpdate.isNewer("v5.8.3b-build.17", "v5.8.3b-build.16"))
        org.junit.Assert.assertFalse(AppUpdate.isNewer("v5.8.3b-build.16", "v5.8.3b-build.17"))
        org.junit.Assert.assertFalse(AppUpdate.isNewer("v5.8.3b-build.17", "v5.8.3b-build.17"))
    }

    @Test
    fun parsesExactAssetFromSha256Sums() {
        val manifest = "$digest  Rustify-5.8.4-arm64-v8a.apk\n${"b".repeat(64)}  other.apk\n"
        assertEquals(digest, AppUpdate.expectedSha256(manifest, "Rustify-5.8.4-arm64-v8a.apk"))
    }

    @Test
    fun acceptsGnuBinaryMarkerAndLeadingDotSlash() {
        assertEquals(digest, AppUpdate.expectedSha256("$digest *./release.apk\n", "release.apk"))
    }

    @Test
    fun rejectsMissingAndDuplicateEntries() {
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdate.expectedSha256("$digest  other.apk\n", "release.apk")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdate.expectedSha256("$digest  release.apk\n$digest  release.apk\n", "release.apk")
        }
    }

    @Test
    fun verifiedApkReplacementKeepsNewFileAndRemovesBackup() {
        val directory = Files.createTempDirectory("rustify-apk-test").toFile()
        try {
            val old = File(directory, "release.apk").apply { writeText("old verified apk") }
            val staged = File(directory, "staged.part").apply { writeText("new verified apk") }
            AppUpdate.commitVerifiedApk(staged, old)
            assertEquals("new verified apk", old.readText())
            assertEquals(false, staged.exists())
            assertEquals(emptyList<File>(), directory.listFiles()?.filter { it.name.endsWith(".bak") })
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun failedApkReplacementPreservesPreviousVerifiedFile() {
        val directory = Files.createTempDirectory("rustify-apk-test").toFile()
        try {
            val old = File(directory, "release.apk").apply { writeText("old verified apk") }
            val missing = File(directory, "missing.part")
            assertThrows(IllegalStateException::class.java) { AppUpdate.commitVerifiedApk(missing, old) }
            assertEquals("old verified apk", old.readText())
        } finally { directory.deleteRecursively() }
    }
    @Test
    fun rejectsUnsafeAssetNames() {
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdate.expectedSha256("$digest  ../release.apk\n", "../release.apk")
        }
    }
}
