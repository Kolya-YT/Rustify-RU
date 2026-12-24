package com.varuna.rustify.update

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class AppUpdateVersionTest {
    @Test
    fun buildSuffixIsPartOfInstalledVersion() {
        assertTrue(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b"))
        assertTrue(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b-build.17"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b-build.18"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.17", "5.8.3b-build.18"))
    }

    @Test
    fun installedReleaseAssetDigestSuppressesFalseUpdate() {
        val digest = "a".repeat(64)
        assertTrue(AppUpdate.sameInstalledAsset(digest, "sha256:$digest"))
        assertTrue(AppUpdate.sameInstalledAsset(digest.uppercase(), digest))
        assertFalse(AppUpdate.sameInstalledAsset(null, digest))
        assertFalse(AppUpdate.sameInstalledAsset(digest, null))
        assertFalse(AppUpdate.sameInstalledAsset(digest, "sha256:not-a-digest"))
        assertFalse(AppUpdate.sameInstalledAsset(digest, "b".repeat(64)))
    }

    @Test
    fun semanticVersionStillWinsOverBuildNumber() {
        assertTrue(AppUpdate.isNewer("v5.8.4b-build.1", "5.8.3b-build.99"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.99", "5.8.4b-build.1"))
    }
}
