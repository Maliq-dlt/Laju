package id.laju.core.backup

import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        /** Not a LAJU-BACKUP-1 file, unsupported parameters, truncated, trailing bytes or oversize. */
        FORMAT,

        /** Wrong passphrase OR tampered/corrupted ciphertext: deliberately indistinguishable (§10.3 step 2). */
        AUTH_FAILED,

        /** New backups need >= 16 characters; any passphrase is capped at 1,024 UTF-8 bytes. */
        PASSPHRASE_POLICY,

        /** Decrypted content is not a valid manifest for this account (strict parse, §10.3 step 3). */
        INVALID_CONTENT,
    }
}

/**
 * Portable encrypted backup envelope, profile LAJU-BACKUP-1 (SECURITY §10.2), using platform JCA only.
 * File = header(49) || AES-256-GCM(ciphertext || tag); the whole header is the AAD.
 * Header = magic "LAJU-BACKUP-1"(13) | iterations u32 BE | salt(16) | nonce(12) | ciphertext length u32 BE.
 */
object BackupEnvelope {
    val MAGIC: ByteArray = "LAJU-BACKUP-1".toByteArray(Charsets.US_ASCII)
    const val ITERATIONS = 600_000
    const val SALT_BYTES = 16
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16
    val HEADER_BYTES = MAGIC.size + 4 + SALT_BYTES + NONCE_BYTES + 4 // 49, computed from the literal
    const val MAX_PLAINTEXT_BYTES = 16 * 1024 * 1024
    const val MIN_NEW_PASSPHRASE_CHARS = 16
    const val MAX_PASSPHRASE_BYTES = 1_024
    val MAX_FILE_BYTES get() = HEADER_BYTES + MAX_PLAINTEXT_BYTES + TAG_BYTES

    fun seal(plaintext: ByteArray, passphrase: String, random: SecureRandom = SecureRandom()): ByteArray {
        if (passphrase.codePointCount(0, passphrase.length) < MIN_NEW_PASSPHRASE_CHARS) {
            throw BackupException(BackupException.Reason.PASSPHRASE_POLICY)
        }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        return sealWith(plaintext, passphrase, salt, nonce)
    }

    /** Deterministic form for test vectors only; production always uses [seal] with fresh salt and nonce. */
    internal fun sealWith(plaintext: ByteArray, passphrase: String, salt: ByteArray, nonce: ByteArray): ByteArray {
        checkPassphraseBytes(passphrase)
        if (plaintext.size > MAX_PLAINTEXT_BYTES) throw BackupException(BackupException.Reason.FORMAT)
        require(salt.size == SALT_BYTES && nonce.size == NONCE_BYTES)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC).putInt(ITERATIONS).put(salt).put(nonce).putInt(plaintext.size + TAG_BYTES)
            .array()
        val cipher = cipher(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), nonce, header)
        return header + cipher.doFinal(plaintext)
    }

    /** Validates the whole header and exact length BEFORE the (expensive) key derivation. */
    fun open(file: ByteArray, passphrase: String): ByteArray {
        checkPassphraseBytes(passphrase)
        if (file.size < HEADER_BYTES + TAG_BYTES || file.size > MAX_FILE_BYTES) {
            throw BackupException(BackupException.Reason.FORMAT)
        }
        val buf = ByteBuffer.wrap(file)
        val magic = ByteArray(MAGIC.size).also { buf.get(it) }
        val iterations = buf.int
        val salt = ByteArray(SALT_BYTES).also { buf.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { buf.get(it) }
        val ctLen = buf.int.toLong() and 0xFFFF_FFFFL
        if (!magic.contentEquals(MAGIC) || iterations != ITERATIONS ||
            ctLen < TAG_BYTES || ctLen > MAX_PLAINTEXT_BYTES + TAG_BYTES ||
            ctLen != (file.size - HEADER_BYTES).toLong() // exact length: no truncation, no trailing bytes
        ) {
            throw BackupException(BackupException.Reason.FORMAT)
        }
        val header = file.copyOfRange(0, HEADER_BYTES)
        return try {
            cipher(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), nonce, header)
                .doFinal(file, HEADER_BYTES, file.size - HEADER_BYTES)
        } catch (_: GeneralSecurityException) {
            throw BackupException(BackupException.Reason.AUTH_FAILED)
        }
    }

    /** Reads a SAF stream with a hard cap so an oversize file is rejected before allocation grows unbounded. */
    fun readBounded(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            if (out.size() + n > MAX_FILE_BYTES) throw BackupException(BackupException.Reason.FORMAT)
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }

    private fun checkPassphraseBytes(passphrase: String) {
        // No trim or normalisation: the exact UTF-8 bytes are the secret (§10.2).
        val bytes = passphrase.toByteArray(Charsets.UTF_8).size
        if (bytes == 0 || bytes > MAX_PASSPHRASE_BYTES) throw BackupException(BackupException.Reason.PASSPHRASE_POLICY)
    }

    /**
     * PBKDF2-HMAC-SHA256 via the platform provider (JCA encodes the char[] as UTF-8).
     * Cross-checked against an independent implementation in BackupEnvelopeTest; on-device UTF-8 behaviour
     * still needs an instrumented run (TESTING evidence: NOT_RUN until then).
     */
    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, nonce: ByteArray, aad: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(aad)
        }
}
