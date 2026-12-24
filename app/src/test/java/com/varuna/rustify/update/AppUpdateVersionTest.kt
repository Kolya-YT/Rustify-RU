package com.varuna.rustify.update

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppUpdateVersionTest {
    @Test
    fun buildSuffixIsPartOfInstalledVersion() {
        assertTrue(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b"))
        assertTrue(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b-build.17"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.18", "5.8.3b-build.18"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.17", "5.8.3b-build.18"))
    }

    @Test
    fun semanticVersionStillWinsOverBuildNumber() {
        assertTrue(AppUpdate.isNewer("v5.8.4b-build.1", "5.8.3b-build.99"))
        assertFalse(AppUpdate.isNewer("v5.8.3b-build.99", "5.8.4b-build.1"))
    }
}
