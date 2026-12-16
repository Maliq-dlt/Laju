package id.laju.core.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import id.laju.core.database.LajuDatabase
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM sealing of session records (SECURITY §4.3): fresh provider IV per write, stored with the
 * ciphertext; AAD binds format, purpose and owner so a record can never be replayed into another account.
 */
object SessionSealer {
    const val FORMAT = "LAJU-SESSION-1"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun aad(ownerId: String) = "$FORMAT|session-tokens|$ownerId".toByteArray(Charsets.UTF_8)

    fun seal(key: SecretKey, ownerId: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key) // provider-generated random IV, never a fixed nonce
        cipher.updateAAD(aad(ownerId))
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "Unexpected GCM IV size" }
        return iv + cipher.doFinal(plaintext)
    }

    /** Null when the blob is corrupt, tampered, bound to another owner, or the key changed. */
    fun open(key: SecretKey, ownerId: String, blob: ByteArray): ByteArray? {
        if (blob.size < IV_BYTES + TAG_BITS / 8) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES))
            cipher.updateAAD(aad(ownerId))
            cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun encode(t: AuthTokens): ByteArray = JSONObject()
        .put("owner_id", t.ownerId)
        .put("access_token", t.accessToken)
        .put("refresh_token", t.refreshToken)
        .put("expires_at_ms", t.expiresAtMs)
        .put("email", t.email)
        .put("verified_project", t.verifiedProject)
        .toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray, expectedOwner: String): AuthTokens? = try {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        AuthTokens(o.getString("owner_id"), o.getString("access_token"), o.getString("refresh_token"),
            o.getLong("expires_at_ms"), o.opt("email") as? String, o.opt("verified_project") as? String)
            .takeIf { it.ownerId == expectedOwner }
    } catch (_: JSONException) {
        null
    }
}

/**
 * Per-account session storage in no-backup internal storage, sealed with a non-exportable Keystore key.
 * ponytail: the key does not require user authentication so the background sync worker can refresh;
 * an app-level biometric/device-credential lock (SECURITY §4.3) is a separate R4 decision.
 */
class SessionVault(context: Context) {
    private val dir = context.noBackupFilesDir
    private val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    fun save(tokens: AuthTokens) {
        val plain = SessionSealer.encode(tokens)
        val sealed = try {
            SessionSealer.seal(key(tokens.ownerId, create = true)!!, tokens.ownerId, plain)
        } catch (_: GeneralSecurityException) {
            // Key permanently invalidated: safe to replace because we are writing freshly issued tokens,
            // not re-encrypting older data with a new key.
            keyStore.deleteEntry(alias(tokens.ownerId))
            SessionSealer.seal(key(tokens.ownerId, create = true)!!, tokens.ownerId, plain)
        }
        write(sessionFile(tokens.ownerId), sealed)
    }

    /**
     * Null if absent or unreadable. An invalidated/changed key only costs a fresh sign-in: tokens are
     * re-issued by the server, and Room data/outbox are not sealed with this key, so nothing is lost.
     */
    fun load(ownerId: String): AuthTokens? {
        val file = sessionFile(ownerId)
        if (!file.exists()) return null
        val key = try {
            key(ownerId, create = false)
        } catch (_: GeneralSecurityException) {
            null
        } ?: return null
        val bytes = try {
            AtomicFile(file).readFully()
        } catch (_: IOException) {
            return null
        }
        return SessionSealer.open(key, ownerId, bytes)?.let { SessionSealer.decode(it, ownerId) }
    }

    /** Removes the sealed tokens and their key; the next sign-in creates a fresh key. */
    fun delete(ownerId: String) {
        AtomicFile(sessionFile(ownerId)).delete()
        try {
            keyStore.deleteEntry(alias(ownerId))
        } catch (_: java.security.KeyStoreException) {
            // Already gone or Keystore unavailable: the sealed file is deleted, so the key protects nothing.
        }
    }

    fun currentOwner(): String? = File(dir, CURRENT).takeIf { it.exists() }?.let {
        try {
            String(AtomicFile(it).readFully(), Charsets.UTF_8).takeIf { id -> id.matches(OWNER) }
        } catch (_: IOException) {
            null
        }
    }

    fun setCurrentOwner(ownerId: String?) {
        val file = File(dir, CURRENT)
        if (ownerId == null) AtomicFile(file).delete() else write(file, ownerId.toByteArray(Charsets.UTF_8))
    }

    private fun write(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: IOException) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun sessionFile(ownerId: String) = File(dir, "session-" + LajuDatabase.fileNameFor(ownerId).removeSuffix(".db") + ".bin")

    private fun alias(ownerId: String) = "laju.session." + LajuDatabase.fileNameFor(ownerId).removeSuffix(".db")

    private fun key(ownerId: String, create: Boolean): SecretKey? {
        val alias = alias(ownerId)
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val CURRENT = "current-account"
        val OWNER = Regex("^[0-9a-f-]{36}$")
    }
}
