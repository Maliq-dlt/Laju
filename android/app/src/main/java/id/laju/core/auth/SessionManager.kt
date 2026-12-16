package id.laju.core.auth

import android.content.Context
import id.laju.core.data.OutboxSyncWorker
import id.laju.core.data.SyncEnvironment
import id.laju.core.database.LajuDatabase
import id.laju.core.location.TripRecorderService
import id.laju.core.model.ApiOutcome
import id.laju.core.network.LajuApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface AuthState {
    data object SignedOut : AuthState
    data class SignedIn(val ownerId: String) : AuthState

    /** Local data of [ownerId] is retained. Re-verification is required to reopen it. */
    data class SignInRequired(val ownerId: String) : AuthState
}

/**
 * Account session lifecycle (SECURITY §3.3, §4.4, ROADMAP R1.5). One signed-in account per device; each
 * account has its own Room file and Keystore key; another account's outbox is never sent with these tokens.
 */
class SessionManager(
    context: Context,
    private val auth: GoTrueClient,
    override val apiBaseUrl: String,
    override val apiKey: String? = null,
    private val vault: SessionVault = SessionVault(context),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : SyncEnvironment {
    private val app = context.applicationContext
    private val lock = Any()
    @Volatile private var tokens: AuthTokens? = null // written under [lock]; read lock-free
    private val databases = HashMap<String, LajuDatabase>()
    private val wiping = HashSet<String>() // guarded by [databases]

    private val _state = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    sealed interface WipeResult {
        data object Wiped : WipeResult
        data object RecordingActive : WipeResult

        /** [count] trips/queue items/drafts are not on the server yet; ask again with explicit consent. */
        data class UnsyncedDataPresent(val count: Int) : WipeResult

        /** Sync was still running and did not stop in time; nothing was deleted. */
        data object TryAgain : WipeResult
    }

    sealed interface SignInResult {
        data class SignedIn(val ownerId: String) : SignInResult
        data object InvalidCredentials : SignInResult
        data object Unavailable : SignInResult

        /** A trip is being recorded; stop it before switching or signing in again. */
        data object RecordingActive : SignInResult
    }

    sealed interface SignUpResult {
        data object NeedsConfirmation : SignUpResult
        data object Registered : SignUpResult
        data object Rejected : SignUpResult
        data object Unavailable : SignUpResult
        data object RecordingActive : SignUpResult
    }

    /** Call once from Application.onCreate: reopens the last account without network. */
    fun restore() {
        val owner = vault.currentOwner() ?: return
        val restored = vault.load(owner)?.takeIf { it.offlineEmail(owner, apiBaseUrl) != null }
        synchronized(lock) { tokens = restored }
        _state.value = if (restored != null) AuthState.SignedIn(owner) else AuthState.SignInRequired(owner)
        if (restored != null) OutboxSyncWorker.schedule(app, owner)
    }

    fun offlineEmail(owner: String): String? = tokens?.offlineEmail(owner, apiBaseUrl)

    suspend fun signIn(email: String, password: String): SignInResult = withContext(Dispatchers.IO) {
        if (TripRecorderService.snapshot.value.recording) return@withContext SignInResult.RecordingActive
        when (val r = auth.signIn(email, password)) {
            AuthResult.InvalidCredentials, AuthResult.SessionRevoked -> SignInResult.InvalidCredentials
            AuthResult.Unavailable -> SignInResult.Unavailable
            is AuthResult.SignUpAccepted -> SignInResult.InvalidCredentials
            is AuthResult.Ok -> acceptTokens(r.tokens.copy(email = r.tokens.email ?: email.trim()))
        }
    }

    /** Additive local-self-signup path. The normal project has this disabled in Auth. */
    suspend fun signUp(email: String, password: String, name: String): SignUpResult = withContext(Dispatchers.IO) {
        if (TripRecorderService.snapshot.value.recording) return@withContext SignUpResult.RecordingActive
        when (val result = auth.signUp(email, password, name)) {
            is AuthResult.Ok -> SignUpResult.Registered
            is AuthResult.SignUpAccepted -> if (result.needsConfirmation) {
                SignUpResult.NeedsConfirmation
            } else SignUpResult.Rejected
            AuthResult.InvalidCredentials, AuthResult.SessionRevoked -> SignUpResult.Rejected
            AuthResult.Unavailable -> SignUpResult.Unavailable
        }
    }

    fun googleAuthorizeUrl(pkce: PkceState): String =
        auth.googleAuthorizeUrl("strive://auth/callback", pkce.state, pkce.challenge)

    suspend fun completeGoogle(code: String, verifier: String, state: String, expectedState: String): SignInResult =
        withContext(Dispatchers.IO) {
            if (TripRecorderService.snapshot.value.recording) return@withContext SignInResult.RecordingActive
            if (state != expectedState) return@withContext SignInResult.InvalidCredentials
            when (val result = auth.exchangePkce(code, verifier)) {
                is AuthResult.Ok -> acceptTokens(result.tokens)
                AuthResult.InvalidCredentials, AuthResult.SessionRevoked -> SignInResult.InvalidCredentials
                AuthResult.Unavailable, is AuthResult.SignUpAccepted -> SignInResult.Unavailable
            }
        }

    private suspend fun acceptTokens(candidate: AuthTokens): SignInResult {
        // A fresh session may start sync and unlock local data only after /me confirms its owner.
        val api = LajuApiClient(apiBaseUrl, { candidate.accessToken }, apiKey)
        val info = (api.getAccount() as? ApiOutcome.Success)?.data
        val tokens = candidate.verifiedFor(info, apiBaseUrl) ?: run {
            auth.signOut(candidate.accessToken)
            return SignInResult.Unavailable
        }
        val owner = tokens.ownerId
        val previous = vault.currentOwner()
        if (previous != null && previous != owner) closeAccount(previous) // keeps A's data, locked
        vault.save(tokens)
        vault.setCurrentOwner(owner)
        synchronized(lock) { this.tokens = tokens }
        database(owner).outbox().releaseAuthHolds()
        _state.value = AuthState.SignedIn(owner)
        OutboxSyncWorker.schedule(app, owner)
        return SignInResult.SignedIn(owner)
    }

    /**
     * Ends the session on this device. Refused while recording (stop the trip first). Pending trips and
     * outbox stay in the account's own database and resume after the same account signs in again.
     */
    suspend fun signOut(): Boolean = withContext(Dispatchers.IO) {
        if (TripRecorderService.snapshot.value.recording) return@withContext false
        val owner = vault.currentOwner() ?: return@withContext true
        val old = synchronized(lock) { tokens.also { tokens = null } }
        closeAccount(owner)
        vault.delete(owner)
        vault.setCurrentOwner(null)
        _state.value = AuthState.SignedOut
        old?.let { auth.signOut(it.accessToken) } // best effort; offline logout does not claim revocation
        true
    }

    /**
     * Local wipe (SECURITY §11, F13): deletes this account's database, tokens and key from THIS device only.
     * It never claims the cloud copy is deleted; unsent data is only discarded with explicit consent, and
     * files the owner exported elsewhere are not touched.
     */
    suspend fun wipeLocalData(ownerId: String, discardUnsynced: Boolean): WipeResult = withContext(Dispatchers.IO) {
        if (TripRecorderService.snapshot.value.recording) return@withContext WipeResult.RecordingActive
        val unsynced = database(ownerId).outbox().unsyncedCount()
        if (unsynced > 0 && !discardUnsynced) return@withContext WipeResult.UnsyncedDataPresent(unsynced)
        // Block reopening, cancel sync and wait until a running worker has really stopped: closing or
        // deleting the file under it would crash it or let it recreate an empty database.
        synchronized(databases) { wiping += ownerId }
        try {
            OutboxSyncWorker.cancel(app, ownerId)
            if (!awaitSyncStopped(ownerId)) {
                OutboxSyncWorker.schedule(app, ownerId) // keep the queue moving; owner can retry the wipe
                return@withContext WipeResult.TryAgain
            }
            wipeLocked(ownerId)
        } finally {
            synchronized(databases) { wiping -= ownerId }
        }
        WipeResult.Wiped
    }

    private suspend fun awaitSyncStopped(ownerId: String): Boolean {
        repeat(WIPE_WAIT_STEPS) {
            if (!OutboxSyncWorker.isRunning(app, ownerId)) return true
            delay(WIPE_WAIT_STEP_MS)
        }
        return false
    }

    private fun wipeLocked(ownerId: String) {
        val old = synchronized(lock) {
            tokens?.takeIf { it.ownerId == ownerId }.also { if (it != null) tokens = null }
        }
        vault.delete(ownerId)
        if (vault.currentOwner() == ownerId) {
            vault.setCurrentOwner(null)
            _state.value = AuthState.SignedOut
        }
        synchronized(databases) { databases.remove(ownerId) }?.close() // worker stopped; file goes next
        app.deleteDatabase(LajuDatabase.fileNameFor(ownerId))
        old?.let { auth.signOut(it.accessToken) } // best effort, like sign-out
    }

    override fun requestSync(ownerId: String) = OutboxSyncWorker.schedule(app, ownerId)

    /** Lock-free: must not wait behind a network refresh in [accessTokenFor]. */
    override fun isSignedIn(ownerId: String): Boolean = tokens?.ownerId == ownerId

    /**
     * Single-flight refresh per process. Returns null when the owner is not the signed-in account or the
     * session was revoked (worker holds the queue); throws IOException when auth is just unreachable, so
     * the queue backs off instead of being held for a sign-in that is not needed.
     */
    override fun accessTokenFor(ownerId: String): String? = synchronized(lock) {
        val current = tokens?.takeIf { it.ownerId == ownerId } ?: return null
        if (current.expiresAtMs - nowMs() > REFRESH_MARGIN_MS) return current.accessToken
        when (val r = auth.refresh(current.refreshToken)) {
            is AuthResult.Ok -> {
                if (r.tokens.ownerId != ownerId) { // never let a refresh switch identity
                    revoke(ownerId)
                    return null
                }
                val refreshed = r.tokens.copy(email = r.tokens.email ?: current.email, verifiedProject = current.verifiedProject)
                vault.save(refreshed)
                tokens = refreshed
                r.tokens.accessToken
            }
            AuthResult.SessionRevoked, AuthResult.InvalidCredentials, is AuthResult.SignUpAccepted -> {
                revoke(ownerId)
                null
            }
            AuthResult.Unavailable -> throw IOException("Auth temporarily unavailable")
        }
    }

    override fun database(ownerId: String): LajuDatabase = synchronized(databases) {
        check(ownerId !in wiping) { "Local data of this account is being deleted" }
        databases.getOrPut(ownerId) { LajuDatabase.open(app, ownerId) }
    }

    internal fun requireLogin(ownerId: String) = synchronized(lock) {
        if (tokens?.ownerId == ownerId) revoke(ownerId)
    }

    private fun revoke(ownerId: String) {
        tokens = null
        vault.delete(ownerId)
        _state.value = AuthState.SignInRequired(ownerId)
    }

    /**
     * Stops background sync for the account. Its database is deliberately NOT closed: a drain or command
     * still running would crash on a closed connection. Isolation comes from the per-account file and from
     * [accessTokenFor]/[isSignedIn] refusing every owner but the signed-in one.
     * ponytail: one open handle per account used in this process; close on app exit if that ever matters.
     */
    private fun closeAccount(ownerId: String) {
        OutboxSyncWorker.cancel(app, ownerId)
    }

    private companion object {
        const val REFRESH_MARGIN_MS = 60_000L
        private const val WIPE_WAIT_STEPS = 50 // x 200 ms = 10 s; DB calls in the worker are cancellable
        private const val WIPE_WAIT_STEP_MS = 200L
    }
}
