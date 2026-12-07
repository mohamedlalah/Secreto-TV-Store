package com.secreto.tvstore

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LocalizationTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun keys(dir: String): Set<String> =
        Regex("""<(string|plurals) name="([^"]+)"(?![^>]*translatable="false")""")
            .findAll(File(res, "$dir/strings.xml").readText()).map { it.groupValues[2] }.toSet()

    private fun text(dir: String) = File(res, "$dir/strings.xml").readText()

    @Test fun frenchAndArabicTranslateEveryString() {
        val en = keys("values")
        assertEquals(en, keys("values-fr"))
        assertEquals(en, keys("values-ar"))
    }

    @Test fun taglineIsLocalized() {
        assertTrue(text("values").contains(">Discover. Install. Update.<"))
        assertTrue(text("values-fr").contains(">Découvrez. Installez. Mettez à jour.<"))
        assertTrue(text("values-ar").contains(">اكتشف. ثبّت. حدّث.<"))
    }

    @Test fun noIptvWordingAnywhereInTheUi() {
        for (dir in listOf("values", "values-fr", "values-ar")) assertFalse(dir, text(dir).contains("IPTV", ignoreCase = true))
    }

    @Test fun languagesKeepTheirStoredIndexAndCycleInDisplayOrder() {
        assertEquals(listOf("", "en", "ar", "fr"), Prefs.languages)
        assertEquals(listOf("", "en", "fr", "ar"), Prefs.languageOrder.map { Prefs.languages[it] })
    }

    @Test fun newInstallsStartDarkEmeraldAndUpdatesKeepTheOldLook() {
        assertEquals(Prefs.EMERALD to Prefs.THEME_DARK, Prefs.firstRunDefaults(freshInstall = true))
        assertEquals(0 to 0, Prefs.firstRunDefaults(freshInstall = false))
        assertEquals(R.string.accent_emerald, Prefs.accents[Prefs.EMERALD].first)
        assertEquals(R.string.theme_dark, Prefs.themes[Prefs.THEME_DARK])
    }

    @Test fun frenchCatalogTextIsParsed() {
        val o = JSONObject(
            """{"id":"x-app","repo":"play:com.example.x","distribution":"GOOGLE_PLAY","name":"X","package":"com.example.x",
               "room":"Tools","collection":"official","note":"Device tools","desc":"d","maker":"SecretoTools",
               "ar":{"note":"أدوات"},"fr":{"note":"Outils de l’appareil","desc":"Description"},"version":"","date":""}""",
        )
        val a = Catalog.parse(o)
        assertEquals("Outils de l’appareil", a.noteFr)
        assertEquals("Description", a.descFr)
    }
}
