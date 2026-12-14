package id.laju.core.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** SECURITY §10.2 profile LAJU-BACKUP-1. Vector produced independently with Python `cryptography` (OpenSSL). */
class BackupEnvelopeTest {
    private val pass = "kunci-cadangan-ñ-🚗-laju-2026" // synthetic, test-only
    private val salt = ByteArray(16) { it.toByte() }
    private val nonce = ByteArray(12) { (100 + it).toByte() }
    private val plain = """{"schema_version":1,"synthetic":"FX-BACKUP-VECTOR"}""".toByteArray()
    private val vector = hex(
        "4c414a552d4241434b55502d31000927c0000102030405060708090a0b0c0d0e0f6465666768696a6b6c6d6e6f00000043" +
            "5f4b2b4d9837e6d17d04cb03c7d691c6d7aaf5c9fe8171d48d9d0ba1f187f90a62fc281c336c688279a4002edd1da4d0" +
            "5d09f97a112d00b94d2f84f4db4bc5359fd0c9",
    )

    @Test fun header_is49Bytes_fromLiteralMagic() {
        assertEquals(13, BackupEnvelope.MAGIC.size)
        assertEquals(49, BackupEnvelope.HEADER_BYTES)
    }

    @Test fun matchesIndependentVector_bothDirections() {
        assertEquals("passphrase must be UTF-8 encoded", "6b756e63692d636164616e67616e2dc3b12df09f9a972d6c616a752d32303236", pass.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) })
        assertArrayEquals(vector, BackupEnvelope.sealWith(plain, pass, salt, nonce))
        assertArrayEquals(plain, BackupEnvelope.open(vector, pass))
    }

    @Test fun wrongPassphrase_andTampering_lookIdentical() {
        expect(BackupException.Reason.AUTH_FAILED) { BackupEnvelope.open(vector, pass + "x") }
        val flippedBody = vector.copyOf().also { it[60] = (it[60].toInt() xor 1).toByte() }
        expect(BackupException.Reason.AUTH_FAILED) { BackupEnvelope.open(flippedBody, pass) }
        val flippedSalt = vector.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() } // header is AAD + KDF input
        expect(BackupException.Reason.AUTH_FAILED) { BackupEnvelope.open(flippedSalt, pass) }
    }

    @Test fun structuralProblems_rejectedBeforeKeyDerivation() {
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.open(vector.copyOf(vector.size - 1), pass) } // truncated
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.open(vector + 0, pass) } // trailing byte
        val otherIterations = vector.copyOf().also { it[16] = 0x0A }
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.open(otherIterations, pass) }
        val badMagic = vector.copyOf().also { it[0] = 'X'.code.toByte() }
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.open(badMagic, pass) }
        val hugeLength = vector.copyOf().also { it[45] = 0x7F }
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.open(hugeLength, pass) }
        expect(BackupException.Reason.FORMAT) { BackupEnvelope.readBounded(ByteArray(BackupEnvelope.MAX_FILE_BYTES + 1).inputStream()) }
    }

    @Test fun passphrasePolicy() {
        expect(BackupException.Reason.PASSPHRASE_POLICY) { BackupEnvelope.seal(plain, "terlalu-pendek") } // 14 chars
        expect(BackupException.Reason.PASSPHRASE_POLICY) { BackupEnvelope.open(vector, "é".repeat(513)) } // 1,026 bytes
        expect(BackupException.Reason.PASSPHRASE_POLICY) { BackupEnvelope.open(vector, "") }
    }

    @Test fun freshSaltAndNonce_eachSeal() {
        val a = BackupEnvelope.seal(plain, pass)
        val b = BackupEnvelope.seal(plain, pass)
        assertEquals(false, a.copyOfRange(17, 45).contentEquals(b.copyOfRange(17, 45)))
        assertArrayEquals(plain, BackupEnvelope.open(a, pass))
    }

    private fun expect(reason: BackupException.Reason, block: () -> Unit) {
        try {
            block()
            fail("expected $reason")
        } catch (e: BackupException) {
            assertEquals(reason, e.reason)
        }
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
