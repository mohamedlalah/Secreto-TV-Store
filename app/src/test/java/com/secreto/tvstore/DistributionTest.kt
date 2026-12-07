package com.secreto.tvstore

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GITHUB_APK and GOOGLE_PLAY distribution types: validation, parsing and isolation of Play entries from the installer. */
class DistributionTest {
    private val apkEntry = App(
        id = "secreto-tv-launcher", repo = "mohamedlalah/SecretoTVLauncher", name = "Secreto TV Launcher", pkg = "com.secreto.tvlauncher",
        versionCode = 11, versionName = "1.3.3", minSdk = 26, room = "Launchers", note = "n", desc = "", maker = "SecretoTools",
        stars = 0, licence = null, archived = false, streams = false, version = "v1.3.3", date = "2026-11-19",
        certSha256 = "0".repeat(64), art = AppArt(null, null, null, emptyList()),
        apks = listOf(Apk("l.apk", "universal", "https://github.com/mohamedlalah/SecretoTVLauncher/releases/download/v1.3.3/l.apk", 10, "e".repeat(64))),
        releases = emptyList(), forkOf = null, parentStars = 0, collection = "official",
    )

    private val playEntry = apkEntry.copy(
        id = "secreto-tv-shortcuts", repo = "play:com.secreto.tvshortcuts", name = "Secreto TV Shortcuts", pkg = "com.secreto.tvshortcuts",
        versionCode = 0, versionName = null, version = "", date = "", certSha256 = null, apks = emptyList(),
        distribution = Distribution.GOOGLE_PLAY,
    )

    @Test fun bothDistributionTypesAreValid() {
        assertNull(CatalogRules.problem(apkEntry))
        assertNull(CatalogRules.problem(playEntry))
        assertFalse(apkEntry.play)
        assertTrue(playEntry.play)
    }

    @Test fun unknownDistributionIsRejected() {
        listOf("", "github_apk", "DIRECT_URL", "F_DROID", "GOOGLE_PLAY ").forEach {
            assertEquals(it, "unknown distribution", CatalogRules.problem(apkEntry.copy(distribution = it)))
        }
    }

    @Test fun playEntriesNeedAValidPackage() {
        listOf("", "nodots", "com..x", "1com.x", "com.x/evil", "com.x&id=other", "com.x?id=y", "market://details?id=x", "com.x y")
            .forEach { assertEquals(it, "bad package", CatalogRules.problem(playEntry.copy(pkg = it))) }
        assertNull(CatalogRules.problem(playEntry.copy(pkg = "com.secretofnet.secretotoolstv")))
    }

    @Test fun playEntriesCannotCarryApksOrCertificates() {
        assertEquals("google play entry must not list apks", CatalogRules.problem(playEntry.copy(apks = apkEntry.apks)))
        assertEquals("google play entry must not carry a certificate", CatalogRules.problem(playEntry.copy(certSha256 = "0".repeat(64))))
        assertEquals("unknown collection", CatalogRules.problem(playEntry.copy(collection = "everything")))
        assertEquals("art url is not https", CatalogRules.problem(playEntry.copy(art = AppArt("http://x.org/b.png", null, null, emptyList()))))
    }

    @Test fun playEntriesNeverEnterTheApkPipeline() {
        assertFalse(CatalogRules.installable(playEntry))
        assertTrue(CatalogRules.installable(apkEntry))
        // Even a tampered entry that claims Play but lists an APK is neither valid nor installable.
        val smuggled = playEntry.copy(apks = apkEntry.apks, certSha256 = apkEntry.certSha256, versionCode = 11)
        assertNotNull(CatalogRules.problem(smuggled))
        assertFalse(CatalogRules.installable(smuggled))
        assertNull(compatibleApk(playEntry, listOf("armeabi-v7a"), 34))
        assertNull(compatibleApk(smuggled, listOf("armeabi-v7a"), 34))
    }

    @Test fun invalidApkEntriesAreNotInstallable() {
        assertFalse(CatalogRules.installable(apkEntry.copy(certSha256 = null)))
        assertFalse(CatalogRules.installable(apkEntry.copy(apks = listOf(apkEntry.apks[0].copy(sha256 = null)))))
        assertFalse(CatalogRules.installable(apkEntry.copy(distribution = "OTHER")))
    }

    @Test fun playDestinationsAreBuiltFromTheValidatedPackageOnly() {
        assertEquals("market://details?id=com.secreto.tvshortcuts", PlayStore.marketUri("com.secreto.tvshortcuts"))
        assertEquals("https://play.google.com/store/apps/details?id=com.secretotools.hub", PlayStore.webUrl("com.secretotools.hub"))
        listOf("com.x&referrer=evil", "com.x#frag", "intent:#Intent;end", "https://evil.example", "", "com.x\nfoo")
            .forEach { assertNull(it, PlayStore.marketUri(it)); assertNull(it, PlayStore.webUrl(it)) }
        assertEquals("com.android.vending", PlayStore.PACKAGE)
    }

    @Test fun parsesPlayEntriesWithoutApkFields() {
        val o = JSONObject(
            """{"id":"secretotools-tv","repo":"play:com.secretofnet.secretotoolstv","distribution":"GOOGLE_PLAY",
               "name":"SecretoTools TV","package":"com.secretofnet.secretotoolstv","room":"Tools","collection":"official",
               "note":"Device tools","ar":{"note":"أدوات الجهاز","desc":"وصف"},"desc":"d","maker":"SecretoTools",
               "version":"","date":"","art":{"icon":"https://secretotools.com/assets/img/app-icon.png"}}""",
        )
        val a = Catalog.parse(o)
        assertTrue(a.play)
        assertEquals(0L, a.versionCode)
        assertTrue(a.apks.isEmpty())
        assertNull(a.certSha256)
        assertEquals("أدوات الجهاز", a.noteAr)
        assertEquals("وصف", a.descAr)
        assertNull(CatalogRules.problem(a))
        assertFalse(CatalogRules.installable(a))
    }

    @Test fun apkEntriesStillRequireApkFields() {
        val o = JSONObject("""{"id":"x","repo":"a/b","name":"X","package":"a.b","room":"Tools","note":"n","maker":"m","version":"1","date":"2026-01-01","stars":0}""")
        assertTrue(runCatching { Catalog.parse(o) }.isFailure)
        assertEquals(Distribution.GITHUB_APK, Catalog.parse(JSONObject(o.toString()).put("versionCode", 1).put("apks", org.json.JSONArray()).put("releases", org.json.JSONArray())).distribution)
    }

    @Test fun officialCollectionAndShelfGroups() {
        assertTrue("official" in CatalogRules.COLLECTIONS)
        val rooms = Catalog.groups.flatMap { it.second }
        assertEquals("every room belongs to one shelf", rooms.size, rooms.toSet().size)
        listOf("Video", "Tools", "Files & downloads", "Launchers", "Browsers", "Screensavers", "Games", "VPN & network")
            .forEach { assertTrue(it, it in rooms) }
        assertEquals(listOf("media", "tools", "files", "launchers", "browsers", "screensavers", "games", "network"), Catalog.groups.map { it.first })
    }
}
