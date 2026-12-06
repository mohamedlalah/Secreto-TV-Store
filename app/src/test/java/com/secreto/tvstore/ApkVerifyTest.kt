package com.secreto.tvstore

import com.secreto.tvstore.ApkVerify.Archive
import com.secreto.tvstore.ApkVerify.Current
import com.secreto.tvstore.ApkVerify.Failure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class ApkVerifyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val bytes = ByteArray(300_000) { (it * 31 + 7).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun file(content: ByteArray = bytes) = tmp.newFile().apply { writeBytes(content) }

    private val cert = "a".repeat(64)
    private val otherCert = "b".repeat(64)
    private val pkg = "org.example.tv"

    // --- file integrity ---------------------------------------------------------------------

    @Test fun validHashPasses() {
        assertNull(ApkVerify.checkFile(hash, bytes.size.toLong(), file()))
        assertNull(ApkVerify.checkFile(hash, -1, file()))
    }

    @Test fun streamingHashMatchesKnownVector() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", ApkVerify.sha256(ByteArray(0).inputStream()))
        assertEquals(hash, ApkVerify.sha256(bytes.inputStream()))
    }

    @Test fun missingHashIsRejected() {
        assertEquals(Failure.MISSING_HASH, ApkVerify.checkFile(null, bytes.size.toLong(), file()))
        assertEquals(Failure.MISSING_HASH, ApkVerify.checkFile("", bytes.size.toLong(), file()))
    }

    @Test fun malformedHashIsRejected() {
        assertEquals(Failure.MALFORMED_HASH, ApkVerify.checkFile("abc", bytes.size.toLong(), file()))
        assertEquals(Failure.MALFORMED_HASH, ApkVerify.checkFile(hash.uppercase(), bytes.size.toLong(), file()))
        assertEquals(Failure.MALFORMED_HASH, ApkVerify.checkFile("g" + hash.drop(1), bytes.size.toLong(), file()))
        assertEquals(Failure.MALFORMED_HASH, ApkVerify.checkFile("$hash ", bytes.size.toLong(), file()))
    }

    @Test fun mismatchedHashIsRejected() {
        assertEquals(Failure.HASH_MISMATCH, ApkVerify.checkFile("0".repeat(64), bytes.size.toLong(), file()))
    }

    @Test fun corruptedDownloadIsRejected() {
        val corrupted = bytes.copyOf().also { it[150_000] = (it[150_000] + 1).toByte() }
        assertEquals(Failure.HASH_MISMATCH, ApkVerify.checkFile(hash, bytes.size.toLong(), file(corrupted)))
    }

    @Test fun incompleteDownloadIsRejected() {
        val truncated = bytes.copyOf(bytes.size - 1)
        assertEquals(Failure.SIZE_MISMATCH, ApkVerify.checkFile(hash, bytes.size.toLong(), file(truncated)))
        // Even without a size, a truncated file can't match the hash.
        assertEquals(Failure.HASH_MISMATCH, ApkVerify.checkFile(hash, -1, file(truncated)))
    }

    @Test fun missingFileIsUnreadable() {
        assertEquals(Failure.UNREADABLE, ApkVerify.checkFile(hash, bytes.size.toLong(), tmp.root.resolve("absent.apk")))
    }

    @Test fun copyHashingHashesExactlyTheBytesWritten() {
        val out = ByteArrayOutputStream()
        assertEquals(hash, ApkVerify.copyHashing(bytes.inputStream(), out))
        assertTrue(out.toByteArray().contentEquals(bytes))
    }

    @Test fun sameHashComparesExactly() {
        assertTrue(ApkVerify.sameHash(hash, hash))
        assertFalse(ApkVerify.sameHash(hash, "0".repeat(64)))
    }

    // --- archive identity -------------------------------------------------------------------

    private fun archive(p: String = pkg, v: Long = 10, certs: Set<String> = setOf(cert)) = Archive(p, v, certs)

    @Test fun matchingArchivePasses() {
        assertNull(ApkVerify.checkArchive(pkg, 10, cert, archive(), null))
        assertNull(ApkVerify.checkArchive(pkg, 10, cert, archive(), Current(9, setOf(cert))))
    }

    @Test fun unparseableArchiveIsRejected() {
        assertEquals(Failure.UNREADABLE, ApkVerify.checkArchive(pkg, 10, cert, null, null))
    }

    @Test fun packageMismatchIsRejected() {
        assertEquals(Failure.PACKAGE_MISMATCH, ApkVerify.checkArchive(pkg, 10, cert, archive(p = "com.evil.tv"), null))
    }

    @Test fun versionMismatchIsRejected() {
        assertEquals(Failure.VERSION_MISMATCH, ApkVerify.checkArchive(pkg, 10, cert, archive(v = 11), null))
        assertEquals(Failure.VERSION_MISMATCH, ApkVerify.checkArchive(pkg, 10, cert, archive(v = 9), null))
    }

    @Test fun downgradeIsRejected() {
        assertEquals(Failure.DOWNGRADE, ApkVerify.checkArchive(pkg, 10, cert, archive(), Current(11, setOf(cert))))
    }

    @Test fun reinstallOfSameVersionIsAllowed() {
        assertNull(ApkVerify.checkArchive(pkg, 10, cert, archive(), Current(10, setOf(cert))))
    }

    @Test fun certMismatchIsRejected() {
        assertEquals(Failure.CERT_MISMATCH, ApkVerify.checkArchive(pkg, 10, cert, archive(certs = setOf(otherCert)), null))
    }

    @Test fun missingCertIsRejected() {
        assertEquals(Failure.MISSING_CERT, ApkVerify.checkArchive(pkg, 10, null, archive(), null))
        assertEquals(Failure.MISSING_CERT, ApkVerify.checkArchive(pkg, 10, "zz", archive(), null))
        assertEquals(Failure.MISSING_CERT, ApkVerify.checkArchive(pkg, 10, cert, archive(certs = emptySet()), null))
    }

    @Test fun installedAppSignedByOtherKeyIsHeld() {
        assertEquals(
            Failure.INSTALLED_SIGNER_MISMATCH,
            ApkVerify.checkArchive(pkg, 10, cert, archive(), Current(9, setOf(otherCert))),
        )
    }

    @Test fun verifiedKeyRotationIsAccepted() {
        // v3 rotation: the APK's verified lineage contains the old key the installed app has, and the catalog names the new key.
        val rotated = archive(certs = setOf(otherCert, cert))
        assertNull(ApkVerify.checkArchive(pkg, 10, cert, rotated, Current(9, setOf(otherCert))))
    }

    @Test fun unverifiedRotationIsRejected() {
        // New key, no lineage back to the installed key.
        assertEquals(
            Failure.INSTALLED_SIGNER_MISMATCH,
            ApkVerify.checkArchive(pkg, 10, cert, archive(certs = setOf(cert)), Current(9, setOf(otherCert))),
        )
    }
}
