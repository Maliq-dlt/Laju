package id.laju.core.auth

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class SessionCryptoTest {
    private val ownerA = "11111111-1111-4111-8111-111111111111"
    private val ownerB = "22222222-2222-4222-8222-222222222222"
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() // software stand-in for Keystore

    @Test fun sealedRecord_opensOnlyForItsOwner_andDetectsTampering() {
        val tokens = AuthTokens(ownerA, "access", "refresh", 42)
        val blob = SessionSealer.seal(key, ownerA, SessionSealer.encode(tokens))
        assertEquals(tokens, SessionSealer.open(key, ownerA, blob)?.let { SessionSealer.decode(it, ownerA) })
        assertNull("AAD binds the owner", SessionSealer.open(key, ownerB, blob))
        assertNull(SessionSealer.open(key, ownerA, blob.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }))
        assertNull(SessionSealer.open(key, ownerA, ByteArray(10)))
        assertNull("decoded owner must match", SessionSealer.decode(SessionSealer.encode(tokens), ownerB))
    }

    @Test fun onlyVerifiedOwnerAndProjectCanReopenOffline() {
        val project = "https://example.invalid/functions/v1/api-v1"
        val fresh = AuthTokens(ownerA, "access", "refresh", 42, email = "a@example.invalid")
        assertNull(fresh.offlineEmail(ownerA, project))
        val info = id.laju.core.model.AccountInfo(ownerA, id.laju.core.model.AccountStatus.ACTIVE, "aal1", "v1", 1, "")
        val saved = requireNotNull(fresh.verifiedFor(info, project))
        val restored = requireNotNull(SessionSealer.decode(SessionSealer.encode(saved), ownerA))
        assertEquals(fresh.email, restored.offlineEmail(ownerA, project))
        assertNull(restored.offlineEmail(ownerB, project))
        assertNull(restored.offlineEmail(ownerA, "https://other.invalid"))
        assertNull(SessionSealer.decode(SessionSealer.encode(saved), ownerB))
    }

    @Test fun everySeal_usesAFreshNonce() {
        val a = SessionSealer.seal(key, ownerA, byteArrayOf(1))
        val b = SessionSealer.seal(key, ownerA, byteArrayOf(1))
        assertFalse(a.copyOf(12).contentEquals(b.copyOf(12)))
        assertArrayEquals(byteArrayOf(1), SessionSealer.open(key, ownerA, b))
    }

    @Test fun goTrueTokenResponse_parsedStrictly() {
        val ok = JSONObject("""{"access_token":"a","refresh_token":"r","expires_in":1800,"user":{"id":"${ownerA.uppercase()}"}}""")
        assertEquals(AuthTokens(ownerA, "a", "r", 1_000 + 1_800_000), GoTrueClient.parseTokens(ok, 1_000))
        listOf(
            """{"access_token":"a","refresh_token":"r","expires_in":1800,"user":{"id":"not-a-uuid"}}""",
            """{"access_token":"","refresh_token":"r","expires_in":1800,"user":{"id":"$ownerA"}}""",
            """{"access_token":"a","refresh_token":"r","expires_in":0,"user":{"id":"$ownerA"}}""",
        ).forEach {
            try {
                GoTrueClient.parseTokens(JSONObject(it), 0)
                error("accepted $it")
            } catch (_: IllegalArgumentException) {
            }
        }
    }
}
