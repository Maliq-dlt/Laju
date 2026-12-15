package id.laju.preview

import com.sun.net.httpserver.HttpServer
import id.laju.core.auth.AuthResult
import id.laju.core.auth.GoTrueClient
import id.laju.core.auth.Pkce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class AuthRegistrationTest {
    @Test fun emailSignupAcceptsConfirmationWithoutCreatingLocalSession() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/auth/v1/signup") { exchange ->
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            assertTrue(body.contains("demo@example.invalid"))
            val response = """{"user":{"id":"00000000-0000-4000-8000-000000000001"}}"""
            exchange.sendResponseHeaders(200, response.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(response.toByteArray()) }
        }
        server.start()
        try {
            val client = GoTrueClient("http://127.0.0.1:${server.address.port}", "public-test")
            assertEquals(
                AuthResult.SignUpAccepted("00000000-0000-4000-8000-000000000001", true),
                client.signUp("demo@example.invalid", "password123"),
            )
        } finally {
            server.stop(0)
        }
    }

    @Test fun pkceUrlContainsProviderAndRedirectState() {
        val pkce = Pkce.new()
        val client = GoTrueClient("http://127.0.0.1:54321", "public-test")
        val url = client.googleAuthorizeUrl("strive://auth/callback", pkce.state, pkce.challenge)
        assertTrue(url.contains("provider=google"))
        assertTrue(url.contains("flow_type=pkce"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("strive%3A%2F%2Fauth%2Fcallback"))
        assertTrue(pkce.verifier.length >= 43)
        assertEquals(43, pkce.challenge.length)
        assertTrue(pkce.state.isNotBlank())
    }
}
