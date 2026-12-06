package com.secreto.tvstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CatalogRulesTest {
    private val good = App(
        id = "jellyfin-androidtv", repo = "jellyfin/jellyfin-androidtv", name = "Jellyfin", pkg = "org.jellyfin.androidtv",
        versionCode = 200199, versionName = "0.20.1", minSdk = 23, room = "Video", note = "n", desc = "", maker = "Jellyfin",
        stars = 0, licence = "GPL-2.0", archived = false, streams = false, version = "v0.20.1", date = "2026-11-26",
        certSha256 = "d".repeat(64), art = AppArt("https://raw.githubusercontent.com/x/banner.png", null, null, emptyList()),
        apks = listOf(Apk("a.apk", "universal", "https://github.com/jellyfin/a.apk", 100, "e".repeat(64))),
        releases = emptyList(), forkOf = null, parentStars = 0, collection = "opensource",
    )

    private fun apk(url: String = "https://github.com/a.apk", abi: String = "universal", size: Long = 1, sha: String? = "e".repeat(64)) =
        Apk("a.apk", abi, url, size, sha)

    @Test fun validEntryPasses() = assertNull(CatalogRules.problem(good))

    @Test fun malformedEntriesAreRejected() {
        listOf(
            good.copy(id = "Bad Id"),
            good.copy(pkg = "nodots"),
            good.copy(versionCode = 0),
            good.copy(certSha256 = null),
            good.copy(certSha256 = "D".repeat(64)),
            good.copy(collection = null),
            good.copy(collection = "everything"),
            good.copy(minSdk = 0),
            good.copy(apks = emptyList()),
            good.copy(apks = listOf(apk(sha = null))),
            good.copy(apks = listOf(apk(sha = "e".repeat(63)))),
            good.copy(apks = listOf(apk(size = 0))),
            good.copy(apks = listOf(apk(abi = "any"))),
            good.copy(apks = listOf(apk(abi = "mips"))),
        ).forEach { assertNotNull(it.toString(), CatalogRules.problem(it)) }
    }

    @Test fun insecureUrlsAreRejected() {
        listOf(
            "http://github.com/a.apk", "ftp://github.com/a.apk", "https://user:pw@github.com/a.apk",
            "https:///a.apk", "https://github.com/a b.apk", "file:///sdcard/a.apk", "",
        ).forEach { assertEquals(it, "apk url is not https", CatalogRules.problem(good.copy(apks = listOf(apk(url = it))))) }
        assertEquals("art url is not https", CatalogRules.problem(good.copy(art = AppArt("http://x.org/b.png", null, null, emptyList()))))
    }

    @Test fun onlyTheExactCatalogEntryIsTrusted() {
        val catalog = listOf(good)
        assertSame(good, CatalogRules.trusted(catalog, good.copy()))
        assertNull(CatalogRules.trusted(catalog, good.copy(id = "something-else")))
        assertNull(CatalogRules.trusted(catalog, good.copy(certSha256 = "f".repeat(64))))
        assertNull(CatalogRules.trusted(catalog, good.copy(apks = listOf(apk(url = "https://evil.example/a.apk")))))
        assertNull(CatalogRules.trusted(emptyList(), good))
    }
}
