package com.secreto.tvstore

import com.secreto.tvstore.CatalogTrust.Freshness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant

class CatalogTrustTest {
    private val data = """{"format":"secreto-tv-store-catalog/1","generated":"2026-12-01T00:00:00Z","apps":[]}""".toByteArray()

    private fun keyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private fun sign(bytes: ByteArray, pair: KeyPair) = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(bytes); sign() }
    private fun spec(vararg keys: Pair<String, KeyPair>) = keys.joinToString(";") { (id, k) -> "$id=${Hex.encode(k.public.encoded)}" }

    private val trusted = keyPair()
    private val keys = CatalogTrust.parseKeys(spec("prod-1" to trusted))

    @Test fun validSignatureFromTrustedKeyPasses() {
        assertEquals("prod-1", CatalogTrust.verify(data, "prod-1 ${Hex.encode(sign(data, trusted))}\n", keys))
    }

    @Test fun invalidSignatureIsRejected() {
        val changed = data.copyOf().also { it[5] = (it[5] + 1).toByte() }
        assertNull(CatalogTrust.verify(changed, "prod-1 ${Hex.encode(sign(data, trusted))}", keys))
    }

    @Test fun untrustedKeyIsRejected() {
        val attacker = keyPair()
        assertNull(CatalogTrust.verify(data, "evil ${Hex.encode(sign(data, attacker))}", keys))
        // Attacker reuses a trusted key id.
        assertNull(CatalogTrust.verify(data, "prod-1 ${Hex.encode(sign(data, attacker))}", keys))
    }

    @Test fun malformedSignatureFileIsRejected() {
        val sig = Hex.encode(sign(data, trusted))
        assertNull(CatalogTrust.verify(data, "", keys))
        assertNull(CatalogTrust.verify(data, sig, keys))
        assertNull(CatalogTrust.verify(data, "prod-1 $sig extra", keys))
        assertNull(CatalogTrust.verify(data, "prod-1 zz$sig", keys))
        assertNull(CatalogTrust.verify(data, "prod-1 ", keys))
    }

    @Test fun malformedKeySpecsAreIgnored() {
        assertTrue(CatalogTrust.parseKeys("").isEmpty())
        assertTrue(CatalogTrust.parseKeys("a=;=00;b=zz;c=0011").isEmpty())
        assertEquals(setOf("k1", "k2"), CatalogTrust.parseKeys(spec("k1" to keyPair(), "k2" to keyPair())).keys)
    }

    @Test fun rotationAcceptsEitherTrustedKey() {
        val next = keyPair()
        val both = CatalogTrust.parseKeys(spec("prod-1" to trusted, "prod-2" to next))
        assertEquals("prod-1", CatalogTrust.verify(data, "prod-1 ${Hex.encode(sign(data, trusted))}", both))
        assertEquals("prod-2", CatalogTrust.verify(data, "prod-2 ${Hex.encode(sign(data, next))}", both))
    }

    // --- freshness -------------------------------------------------------------------------

    private val now = Instant.parse("2026-12-06T12:00:00Z")

    @Test fun freshCatalogIsAccepted() {
        assertEquals(Freshness.OK, CatalogTrust.freshness("2026-12-05T00:00:00Z", "2027-01-05T00:00:00Z", now, null))
        assertEquals(Freshness.OK, CatalogTrust.freshness("2026-12-05T00:00:00Z", "2027-01-05T00:00:00Z", now, "2026-12-01T00:00:00Z"))
    }

    @Test fun expiredCatalogIsRejected() {
        assertEquals(Freshness.EXPIRED, CatalogTrust.freshness("2026-10-01T00:00:00Z", "2026-11-01T00:00:00Z", now, null))
    }

    @Test fun replayedCatalogIsRejected() {
        assertEquals(Freshness.REPLAYED, CatalogTrust.freshness("2026-12-01T00:00:00Z", "2027-01-01T00:00:00Z", now, "2026-12-01T00:00:00Z"))
    }

    @Test fun rolledBackCatalogIsRejected() {
        assertEquals(Freshness.REPLAYED, CatalogTrust.freshness("2026-11-20T00:00:00Z", "2027-01-01T00:00:00Z", now, "2026-12-01T00:00:00Z"))
    }

    @Test fun malformedDatesAreRejected() {
        assertEquals(Freshness.MALFORMED, CatalogTrust.freshness(null, "2027-01-01T00:00:00Z", now, null))
        assertEquals(Freshness.MALFORMED, CatalogTrust.freshness("2026-12-01", "2027-01-01T00:00:00Z", now, null))
        assertEquals(Freshness.MALFORMED, CatalogTrust.freshness("2026-12-01T00:00:00Z", "soon", now, null))
        assertEquals(Freshness.MALFORMED, CatalogTrust.freshness("2026-12-01T00:00:00Z", "2026-11-01T00:00:00Z", now, null))
    }

    // --- the dev catalog that ships in the debug APK ----------------------------------------

    @Test fun bundledDevCatalogIsSignedByTheTestKeyAndValid() {
        val json = File("src/debug/assets/catalog.json").readBytes()
        val sig = File("src/debug/assets/catalog.sig").readText()
        assertEquals("test-dev-1", CatalogTrust.verify(json, sig, CatalogTrust.parseKeys(BuildConfig.CATALOG_KEYS)))
        val root = org.json.JSONObject(String(json))
        assertEquals(CatalogTrust.FORMAT, root.getString("format"))
        val apps = root.getJSONArray("apps").let { a -> (0 until a.length()).map { Catalog.parse(a.getJSONObject(it)) } }
        assertTrue(apps.isNotEmpty())
        apps.forEach { assertNull(it.id, CatalogRules.problem(it)) }
    }
}
