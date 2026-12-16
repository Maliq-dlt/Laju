package id.laju.core.auth

import id.laju.core.model.AccountInfo
import id.laju.core.model.AccountStatus
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

data class AuthTokens(
    val ownerId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val email: String? = null,
    val verifiedProject: String? = null,
) {
    internal fun verifiedFor(info: AccountInfo?, project: String): AuthTokens? =
        if (info?.ownerId == ownerId && info.accountStatus == AccountStatus.ACTIVE && !email.isNullOrBlank())
            copy(verifiedProject = project, email = email.trim()) else null

    fun offlineEmail(owner: String, project: String): String? =
        email?.takeIf { ownerId == owner && verifiedProject == project && it.isNotBlank() }
}

sealed interface AuthResult {
    data class Ok(val tokens: AuthTokens) : AuthResult

    /** Email registration was accepted. Tokens are present only when confirmation is disabled. */
    data class SignUpAccepted(val ownerId: String?, val needsConfirmation: Boolean) : AuthResult

    /** Wrong email/password on sign-in (never says which, SECURITY §3.1). */
    data object InvalidCredentials : AuthResult

    /** Refresh token rejected: the session was revoked or expired server side; sign in again. */
    data object SessionRevoked : AuthResult

    /** Network, 429 or 5xx: keep local data and tokens, try again later. */
    data object Unavailable : AuthResult
}

/**
 * Minimal Supabase Auth (GoTrue) client over the same platform HTTP stack as LajuApiClient (no second stack).
 * Production keeps signup closed. The additive sign-up call is used only when the owner-approved local
 * preview overlay enables email confirmation and provisioning.
 */
class GoTrueClient(
    supabaseUrl: String,
    private val publishableKey: String,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 10_000,
) {
    private val authBase: String

    init {
        val uri = URI(supabaseUrl.trimEnd('/'))
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1")) {
            "Supabase URL must use HTTPS (SECURITY §5.1)"
        }
        require(publishableKey.isNotBlank()) { "Publishable key missing" }
        authBase = "$uri/auth/v1"
    }

    fun signIn(email: String, password: String): AuthResult =
        token("password", JSONObject().put("email", email).put("password", password), AuthResult.InvalidCredentials)

    /**
     * Additive self-registration hook for the separately approved local signup profile.
     * The normal project configuration keeps signup disabled, so that server remains closed.
     */
    fun signUp(email: String, password: String, name: String? = null): AuthResult = try {
        val body = JSONObject().put("email", email).put("password", password)
        if (!name.isNullOrBlank()) body.put("data", JSONObject().put("display_name", name.trim()))
        requestJson("$authBase/signup", body)
    } catch (_: IOException) {
        AuthResult.Unavailable
    } catch (_: JSONException) {
        AuthResult.Unavailable
    }

    /** Build the Supabase PKCE authorization URL. Provider enablement remains a server setting. */
    fun googleAuthorizeUrl(redirectUri: String, state: String, codeChallenge: String): String {
        val q = listOf(
            "provider" to "google",
            // GoTrue adds code to the redirect URL. Its provider state is separate from ours.
            "redirect_to" to "$redirectUri?state=$state",
            "flow_type" to "pkce",
            "code_challenge" to codeChallenge,
            "code_challenge_method" to "S256",
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8.name())}" }
        return "$authBase/authorize?$q"
    }

    fun exchangePkce(code: String, verifier: String): AuthResult =
        token("pkce", JSONObject().put("auth_code", code).put("code_verifier", verifier), AuthResult.InvalidCredentials)

    fun refresh(refreshToken: String): AuthResult =
        token("refresh_token", JSONObject().put("refresh_token", refreshToken), AuthResult.SessionRevoked)

    /** Revokes this device's session only. Best effort: offline logout does not claim server revocation. */
    fun signOut(accessToken: String): Boolean = try {
        val conn = open("$authBase/logout?scope=local").apply {
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        try {
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    } catch (_: IOException) {
        false
    }

    private fun token(grant: String, body: JSONObject, rejected: AuthResult): AuthResult = try {
        val conn = open("$authBase/token?grant_type=$grant").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            when (val code = conn.responseCode) {
                in 200..299 -> {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    AuthResult.Ok(parseTokens(JSONObject(raw), nowMs()))
                }
                400, 401, 403 -> rejected
                else -> {
                    conn.errorStream?.close()
                    if (code == 422) rejected else AuthResult.Unavailable
                }
            }
        } finally {
            conn.disconnect()
        }
    } catch (_: IOException) {
        AuthResult.Unavailable
    } catch (_: JSONException) {
        AuthResult.Unavailable
    } catch (_: IllegalArgumentException) {
        AuthResult.Unavailable
    }

    private fun requestJson(url: String, body: JSONObject): AuthResult {
        val conn = open(url).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val raw = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (conn.responseCode !in 200..299) {
                return when (conn.responseCode) {
                    400, 401, 403, 422 -> AuthResult.InvalidCredentials
                    else -> AuthResult.Unavailable
                }
            }
            val json = JSONObject(raw)
            if (json.has("access_token") || json.has("refresh_token")) {
                return try { AuthResult.Ok(parseTokens(json, nowMs())) }
                catch (_: IllegalArgumentException) { AuthResult.Unavailable }
            }
            val user = json.optJSONObject("user") ?: json
            val id = user.optString("id").lowercase()
            return if (UUID.matches(id)) AuthResult.SignUpAccepted(id, needsConfirmation = true)
            else AuthResult.Unavailable
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        instanceFollowRedirects = false // never forward credentials across redirects
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        setRequestProperty("apikey", publishableKey)
        setRequestProperty("Accept", "application/json")
    }

    companion object {
        private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

        /** Strict parse of a GoTrue token response; throws on anything unexpected. */
        internal fun parseTokens(json: JSONObject, nowMs: Long): AuthTokens {
            val ownerId = json.getJSONObject("user").getString("id").lowercase()
            require(UUID.matches(ownerId)) { "user.id is not a UUID" }
            val access = json.getString("access_token")
            val refresh = json.getString("refresh_token")
            require(access.isNotBlank() && refresh.isNotBlank()) { "empty token" }
            val expiresIn = json.getLong("expires_in")
            require(expiresIn in 1..86_400) { "expires_in out of range" }
            val email = (json.getJSONObject("user").opt("email") as? String)?.trim()?.takeIf { '@' in it }
            return AuthTokens(ownerId, access, refresh, nowMs + expiresIn * 1_000, email)
        }
    }
}
