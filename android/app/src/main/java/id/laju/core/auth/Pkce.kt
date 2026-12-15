package id.laju.core.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** PKCE state for one browser hand-off. Nothing is persisted or logged. */
data class PkceState(val verifier: String, val challenge: String, val state: String)

object Pkce {
    private val random = SecureRandom()

    fun new(): PkceState {
        val verifier = randomBytes(32)
        val challenge = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII)).base64Url()
        return PkceState(verifier, challenge, randomBytes(24))
    }

    private fun randomBytes(size: Int): String {
        val bytes = ByteArray(size)
        random.nextBytes(bytes)
        return bytes.base64Url()
    }

    private fun ByteArray.base64Url() =
        Base64.getUrlEncoder().withoutPadding().encodeToString(this)
}
