package id.laju.core.data

import id.laju.core.model.ApiErrorEnvelope
import kotlin.math.min

// ARCHITECTURE §9: outbox state machine. Pure Kotlin so it is unit-tested without a device.
// The original event, body and idempotency key are never rewritten; only the state moves.

enum class OutboxState {
    PENDING, // waiting to be claimed
    IN_FLIGHT, // claimed under a lease; a lost response is retried with the SAME key
    RETRY, // transient failure, eligible again at retryAtMs
    HOLD_AUTH, // needs sign-in / reauth; queue held, attempts not consumed
    DONE, // server accepted (or replayed) the event
    CONFLICT, // stale source/cycle/anchor, overlap or mismatch: owner review, never auto-rebased
    REJECTED, // validation failure (422): kept for review, excluded from projection
}

data class OutboxDecision(
    val state: OutboxState,
    val retryAtMs: Long? = null,
    val countsAsAttempt: Boolean = true,
    val reasonCode: String? = null,
)

object OutboxPolicy {
    const val BASE_BACKOFF_MS = 30_000L
    const val MAX_BACKOFF_MS = 6 * 60 * 60 * 1000L // 6 h cap; WorkManager runs are not exact anyway

    /**
     * @param attempts attempts already consumed before this one.
     * @param jitter01 injected [0,1) for deterministic tests (full jitter on the computed delay).
     */
    fun onFailure(error: ApiErrorEnvelope, attempts: Int, nowMs: Long, jitter01: Double): OutboxDecision {
        val code = error.code
        return when {
            error.httpStatus == 401 || code == "REAUTH_REQUIRED" ->
                OutboxDecision(OutboxState.HOLD_AUTH, countsAsAttempt = false, reasonCode = code)
            error.httpStatus == 403 -> // ACCOUNT_DELETING / ACCOUNT_DISABLED: nothing to retry automatically
                OutboxDecision(OutboxState.HOLD_AUTH, countsAsAttempt = false, reasonCode = code)
            error.httpStatus == 409 -> OutboxDecision(OutboxState.CONFLICT, reasonCode = code)
            error.httpStatus == 422 || error.httpStatus == 400 || error.httpStatus == 413 ->
                OutboxDecision(OutboxState.REJECTED, reasonCode = code)
            error.httpStatus == 404 -> OutboxDecision(OutboxState.CONFLICT, reasonCode = code)
            else -> { // 0 (network / invalid response), 429, 5xx
                val serverHintMs = error.retryAfterSeconds?.takeIf { it > 0 }?.times(1000L) ?: 0L
                OutboxDecision(OutboxState.RETRY, retryAtMs = nowMs + backoffMs(attempts, jitter01, serverHintMs), reasonCode = code)
            }
        }
    }

    fun backoffMs(attempts: Int, jitter01: Double, serverHintMs: Long = 0L): Long {
        require(attempts >= 0 && jitter01 in 0.0..1.0)
        val exp = BASE_BACKOFF_MS shl min(attempts, 20)
        val capped = min(exp, MAX_BACKOFF_MS)
        val jittered = (capped / 2) + ((capped / 2) * jitter01).toLong()
        return maxOf(jittered, serverHintMs)
    }
}
