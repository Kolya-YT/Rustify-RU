package com.varuna.rustify.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AppUpdateChecksumTest {
    private val digest = "a".repeat(64)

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
    fun rejectsUnsafeAssetNames() {
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdate.expectedSha256("$digest  ../release.apk\n", "../release.apk")
        }
    }
}
