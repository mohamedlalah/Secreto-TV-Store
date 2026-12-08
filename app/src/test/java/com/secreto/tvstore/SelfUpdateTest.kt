package com.secreto.tvstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The store's own catalog entry drives self-updates only: it is never listed, searched or counted as an app. */
class SelfUpdateTest {
    private fun app(id: String, pkg: String, code: Int? = null, play: Boolean = false) = App(
        id = id, repo = "o/$id", name = id, pkg = pkg, versionCode = 101, versionName = "1.0.1", minSdk = null,
        room = "Tools", note = "", desc = "", maker = "", stars = 0, licence = null, archived = false, iptv = false,
        version = "v1.0.1", date = "2026-12-07", certSha256 = null, art = AppArt(null, null, null, emptyList()),
        apks = emptyList(), releases = emptyList(), forkOf = null, parentStars = 0, code = code,
        distribution = if (play) Distribution.GOOGLE_PLAY else Distribution.GITHUB_APK,
    )

    @After fun reset() { Catalog.apps = emptyList() }

    @Test fun ownEntryIsHiddenButDrivesSelfUpdate() {
        val self = app("secreto-tv-store", BuildConfig.APPLICATION_ID, code = 12345)
        Catalog.apps = listOf(app("a", "p.a"), self, app("b", "p.b"))
        assertEquals(listOf("a", "b"), Catalog.visible.map { it.id })
        assertEquals(self, SelfUpdate.app)
        assertNull(Catalog.byCode("12345"))
        assertFalse(Catalog.recent().any { it.pkg == BuildConfig.APPLICATION_ID })
    }

    @Test fun noOwnEntryNoSelfUpdate() {
        Catalog.apps = listOf(app("a", "p.a"))
        assertNull(SelfUpdate.app)
    }

    @Test fun aGooglePlayListingIsNeverASelfUpdate() {
        Catalog.apps = listOf(app("fake", BuildConfig.APPLICATION_ID, play = true))
        assertNull(SelfUpdate.app)
    }

    @Test
    fun selfUpdateAlwaysNeedsAndroidConfirmation() {
        assertEquals(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_REQUIRED,
            Installer.userAction("com.secreto.tvstore", "com.secreto.tvstore"))
        assertEquals(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED,
            Installer.userAction("com.example.other", "com.secreto.tvstore"))
    }
}
