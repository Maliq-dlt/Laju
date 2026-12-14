package id.laju.core.backup

import id.laju.core.database.LajuDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

/**
 * Export / encrypted backup / restore for ONE signed-in account (ROADMAP R4.4–R4.5, SECURITY §10).
 * The UI must obtain explicit confirmation (and may use a device-credential prompt) before calling these,
 * write/read files through SAF only, and never keep the passphrase in preferences, logs or the clipboard.
 */
class BackupService(
    private val db: LajuDatabase,
    private val ownerId: String,
    private val appVersion: String,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    /** Full portable backup sealed with the owner's passphrase (>= 16 characters). */
    suspend fun exportEncrypted(passphrase: String): ByteArray {
        val plain = manifestBytes()
        return withContext(Dispatchers.Default) { BackupEnvelope.seal(plain, passphrase) }
    }

    /** Plain, readable JSON (same manifest, unencrypted). Show the UI10 warning before writing it. */
    suspend fun exportPlainJson(): ByteArray = manifestBytes()

    /** Plain CSV of trip history. */
    suspend fun exportTripsCsv(): ByteArray =
        BackupManifestCodec.tripsCsv(db.backup().trips()).toByteArray(Charsets.UTF_8)

    /** Dry run: decrypts, validates and counts new/duplicate/conflict without changing anything. */
    suspend fun preview(file: ByteArray, passphrase: String): RestorePlan.Summary =
        db.backup().plan(decode(file, passphrase)).summary

    /**
     * Validated merge into this account's database. Wrong passphrase, tampering or invalid content throws
     * BackupException before any write. Restored trips keep their IDs and frozen bodies, so the server's
     * idempotency makes a later sync safe; a restore is never treated as a server commit.
     */
    suspend fun restore(file: ByteArray, passphrase: String): RestorePlan.Summary =
        db.backup().restore(decode(file, passphrase)).summary

    private suspend fun decode(file: ByteArray, passphrase: String): BackupManifest = withContext(Dispatchers.Default) {
        val plain = BackupEnvelope.open(file, passphrase)
        BackupManifestCodec.decode(String(plain, Charsets.UTF_8), ownerId, nowMs())
    }

    private suspend fun manifestBytes(): ByteArray {
        val data = db.backup().exportData()
        val manifest = BackupManifest(
            exportId = newId(),
            createdAtUtc = Instant.ofEpochMilli(nowMs()).toString(),
            ownerId = ownerId,
            appVersion = appVersion,
            vehicles = data.vehicles,
            trips = data.trips,
            outbox = data.outbox,
            reminders = data.reminders,
        )
        return BackupManifestCodec.encode(manifest).toByteArray(Charsets.UTF_8)
    }
}
