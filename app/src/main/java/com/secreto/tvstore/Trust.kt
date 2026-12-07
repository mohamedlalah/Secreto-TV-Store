package com.secreto.tvstore

// Added by SecretoTools, 2026 (Secreto TV Store). GPL-3.0. See NOTICE.md.

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.time.Instant

object Hex {
    private val HEX = Regex("^[0-9a-fA-F]*$")

    fun decode(s: String): ByteArray? {
        val t = s.trim()
        if (t.length % 2 != 0 || !HEX.matches(t)) return null
        return ByteArray(t.length / 2) { t.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun encode(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
}

/**
 * Catalog authenticity. The catalog is accepted only if `catalog.sig` holds a valid ECDSA P-256/SHA-256
 * signature by one of the keys this build trusts (Config.CATALOG_KEYS), and only if it is fresh and newer
 * than the catalog already accepted.
 *
 * catalog.sig format: one line "<keyId> <hex DER signature>". Key rotation: ship an app update that trusts
 * both the old and the new keyId, switch signing to the new key, later drop the old key. See docs/CATALOG.md.
 */
object CatalogTrust {
    const val FORMAT = "secreto-tv-store-catalog/1"

    fun parseKeys(spec: String): Map<String, PublicKey> = spec.split(';').mapNotNull { entry ->
        val id = entry.substringBefore('=').trim()
        val der = Hex.decode(entry.substringAfter('=', "")) ?: return@mapNotNull null
        if (id.isEmpty() || der.isEmpty()) return@mapNotNull null
        runCatching { id to KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der)) }.getOrNull()
    }.toMap()

    /** Returns the keyId that signed [data], or null when the signature is missing, malformed, wrong or by an untrusted key. */
    fun verify(data: ByteArray, sigFile: String, keys: Map<String, PublicKey>): String? {
        val parts = sigFile.trim().split(Regex("\\s+"))
        if (parts.size != 2) return null
        val key = keys[parts[0]] ?: return null
        val sig = Hex.decode(parts[1])?.takeIf { it.isNotEmpty() } ?: return null
        return if (CatalogUpdate.verify(data, sig, key)) parts[0] else null
    }

    enum class Freshness { OK, MALFORMED, EXPIRED, REPLAYED }

    /**
     * [generated] and [expires] are ISO-8601 instants from the signed catalog. A catalog that is expired, or not
     * strictly newer than the last accepted one ([lastAccepted]), is refused (stale / replayed / rolled back).
     */
    fun freshness(generated: String?, expires: String?, now: Instant, lastAccepted: String?): Freshness {
        val g = instant(generated) ?: return Freshness.MALFORMED
        val e = instant(expires) ?: return Freshness.MALFORMED
        if (!e.isAfter(g)) return Freshness.MALFORMED
        if (now.isAfter(e)) return Freshness.EXPIRED
        val last = instant(lastAccepted)
        if (last != null && !g.isAfter(last)) return Freshness.REPLAYED
        return Freshness.OK
    }

    fun instant(s: String?): Instant? = s?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

/** Rules every catalog entry must pass; entries that fail are dropped and can never be installed. */
object CatalogRules {
    val COLLECTIONS = setOf("official", "recommended", "opensource")
    val ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal")
    private val ID = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val PACKAGE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun httpsUrl(url: String?): Boolean {
        if (url == null || url.any { it.isWhitespace() }) return false
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        return u.scheme == "https" && !u.host.isNullOrEmpty() && u.userInfo == null
    }

    fun validPackage(pkg: String?): Boolean = pkg != null && pkg.length <= 255 && PACKAGE.matches(pkg)

    /**
     * IPTV players, live-TV channel apps and stream aggregators (debrid, torrent, Stremio-style clients) are never
     * listed. General media players and media centres (Kodi, VLC, Jellyfin) and game streaming (Moonlight) are fine.
     * The same rule runs in tools/catalog.py when the owner builds the catalog.
     */
    val IPTV = Regex("iptv|\\bm3u8?\\b|xtream|debrid|torbox|torrserv|stremio|cloudstream|live ?tv\\b|电视直播|直播源|tvbox", RegexOption.IGNORE_CASE)

    fun problem(a: App): String? = when {
        !ID.matches(a.id) -> "bad id"
        !validPackage(a.pkg) -> "bad package"
        a.iptv -> "IPTV and stream-aggregator apps are not allowed"
        a.distribution !in Distribution.ALL -> "unknown distribution"
        a.play -> playProblem(a)
        a.versionCode <= 0 -> "bad versionCode"
        !ApkVerify.validHex64(a.certSha256) -> "missing or malformed certSha256"
        a.collection !in COLLECTIONS -> "unknown collection"
        a.minSdk != null && a.minSdk !in 1..100 -> "bad minSdk"
        a.apks.isEmpty() -> "no apks"
        a.apks.any { !httpsUrl(it.url) } -> "apk url is not https"
        a.apks.any { !ApkVerify.validHex64(it.sha256) } -> "missing or malformed apk sha256"
        a.apks.any { it.size <= 0 } -> "bad apk size"
        a.apks.any { it.abi !in ABIS } -> "unknown apk abi"
        listOfNotNull(a.art.icon, a.art.banner, a.art.feature).plus(a.art.shots).any { !httpsUrl(it) } -> "art url is not https"
        else -> null
    }

    /**
     * A Google Play entry is a listing only: it carries no APK, URL, hash or certificate, so nothing about it can be
     * downloaded or installed by this app. The Play destination is built from the validated package name alone.
     */
    private fun playProblem(a: App): String? = when {
        a.collection !in COLLECTIONS -> "unknown collection"
        a.apks.isNotEmpty() -> "google play entry must not list apks"
        a.certSha256 != null -> "google play entry must not carry a certificate"
        a.versionCode < 0 -> "bad versionCode"
        a.minSdk != null && a.minSdk !in 1..100 -> "bad minSdk"
        listOfNotNull(a.art.icon, a.art.banner, a.art.feature).plus(a.art.shots).any { !httpsUrl(it) } -> "art url is not https"
        else -> null
    }

    /** Only the exact entry from the authenticated catalog can be installed (no arbitrary repositories, no uploads). */
    fun trusted(catalog: List<App>, app: App): App? = catalog.firstOrNull { it.id == app.id }?.takeIf { it == app }

    /** True only for a valid APK entry; Google Play entries can never reach the download/install pipeline. */
    fun installable(a: App): Boolean = !a.play && a.distribution == Distribution.GITHUB_APK && problem(a) == null
}

/** Google Play destinations, built only from a validated package name and handled only by the Play Store app. */
object PlayStore {
    const val PACKAGE = "com.android.vending"

    fun marketUri(pkg: String): String? = if (CatalogRules.validPackage(pkg)) "market://details?id=$pkg" else null

    fun webUrl(pkg: String): String? = if (CatalogRules.validPackage(pkg)) "https://play.google.com/store/apps/details?id=$pkg" else null
}

/** Integrity checks for a downloaded APK. Everything expected comes from the authenticated catalog entry. */
object ApkVerify {
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    enum class Failure {
        MISSING_HASH, MALFORMED_HASH, SIZE_MISMATCH, HASH_MISMATCH, UNREADABLE,
        PACKAGE_MISMATCH, VERSION_MISMATCH, DOWNGRADE, MISSING_CERT, CERT_MISMATCH, INSTALLED_SIGNER_MISMATCH,
    }

    fun validHex64(s: String?): Boolean = s != null && HEX64.matches(s)

    fun expectedHashProblem(s: String?): Failure? = when {
        s.isNullOrEmpty() -> Failure.MISSING_HASH
        !validHex64(s) -> Failure.MALFORMED_HASH
        else -> null
    }

    /** Streaming SHA-256, constant memory. */
    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return Hex.encode(md.digest())
    }

    /** Copies [input] to [out] and returns the SHA-256 of exactly the bytes written. */
    fun copyHashing(input: InputStream, out: OutputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            out.write(buf, 0, n)
        }
        return Hex.encode(md.digest())
    }

    fun sameHash(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Full-file check: expected hash must be present and well formed, size must match, hash must match. */
    fun checkFile(expected: String?, expectedSize: Long, file: File): Failure? {
        expectedHashProblem(expected)?.let { return it }
        if (!file.isFile) return Failure.UNREADABLE
        if (expectedSize > 0 && file.length() != expectedSize) return Failure.SIZE_MISMATCH
        val actual = file.inputStream().use { sha256(it) }
        return if (sameHash(actual, expected!!)) null else Failure.HASH_MISMATCH
    }

    /** What Android's parser reports for the APK. [certs] includes the verified v3 rotation lineage on API 28+. */
    data class Archive(val pkg: String, val versionCode: Long, val certs: Set<String>)

    data class Current(val versionCode: Long, val certs: Set<String>)

    fun checkArchive(expectedPkg: String, expectedVersionCode: Long, expectedCert: String?, archive: Archive?, installed: Current?): Failure? {
        if (archive == null) return Failure.UNREADABLE
        if (archive.pkg != expectedPkg) return Failure.PACKAGE_MISMATCH
        if (archive.versionCode != expectedVersionCode) return Failure.VERSION_MISMATCH
        if (installed != null && archive.versionCode < installed.versionCode) return Failure.DOWNGRADE
        if (!validHex64(expectedCert) || archive.certs.isEmpty()) return Failure.MISSING_CERT
        if (expectedCert !in archive.certs) return Failure.CERT_MISMATCH
        if (installed != null && installed.certs.isNotEmpty() && installed.certs.intersect(archive.certs).isEmpty()) {
            return Failure.INSTALLED_SIGNER_MISMATCH
        }
        return null
    }
}
