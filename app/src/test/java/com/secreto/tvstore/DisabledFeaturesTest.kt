package com.secreto.tvstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Replaces upstream RepoParseTest (7 tests of ManualLinks.parseRepo / Direct.repoOf). Those features were removed:
 * the app can no longer install from an arbitrary GitHub repository or run the HTTP companion server.
 */
class DisabledFeaturesTest {
    private fun absent(name: String) = runCatching { Class.forName("com.secreto.tvstore.$name") }.isFailure

    @Test fun companionServerIsRemoved() {
        assert(absent("Companion")) { "Companion class must not exist" }
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.map { it.readText() }.joinToString("\n")
        assertFalse("no listening sockets", sources.contains("ServerSocket"))
        assertFalse("no companion page", File("src/main/assets/companion.html").exists())
    }

    @Test fun arbitraryRepoInstallIsRemoved() {
        assert(absent("Direct")) { "Direct class must not exist" }
        assert(absent("ManualLinks")) { "ManualLinks class must not exist" }
    }

    @Test fun appsOutsideTheCatalogAreNotTrusted() {
        val notListed = App(
            id = "direct-owner-repo", repo = "owner/repo", name = "X", pkg = "com.x", versionCode = 1, versionName = null,
            minSdk = null, room = "", note = "", desc = "", maker = "", stars = 0, licence = null, archived = false,
            streams = false, version = "1", date = "", certSha256 = "a".repeat(64), art = AppArt(null, null, null, emptyList()),
            apks = listOf(Apk("x.apk", "universal", "https://github.com/owner/repo/x.apk", 1, "b".repeat(64))),
            releases = emptyList(), forkOf = null, parentStars = 0, collection = "recommended",
        )
        assertNull(CatalogRules.trusted(emptyList(), notListed))
    }

    @Test fun manifestRequestsNoExtraPrivileges() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val perms = Regex("uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "android.permission.INTERNET",
                "android.permission.REQUEST_INSTALL_PACKAGES",
                "android.permission.REQUEST_DELETE_PACKAGES",
                "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            ),
            perms,
        )
        listOf("AccessibilityService", "shizuku", "BIND_DEVICE_ADMIN").forEach { assertFalse(it, manifest.contains(it, ignoreCase = true)) }
    }

    @Test fun noUpstreamEndpointsRemain() {
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .filterNot { it.name == "Config.kt" }.map { it.readText() }.joinToString("\n")
        listOf("wingedpanther", "openshelf", "discord.gg", "virustotal.com/api").forEach { assertFalse(it, sources.contains(it, ignoreCase = true)) }
    }
}
