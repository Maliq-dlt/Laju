package id.laju.core.data

import org.json.JSONObject
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * The server's `payload_hash` for a trip (handlers.ts createTrip: sha256 of canonicalJson over the parsed,
 * normalised fields). Lets reconcile tell "applied with this exact content" from "same id, other content"
 * without a second mutation. Cross-checked against vectors produced by the server's own sha256Hex.
 */
object TripPayloadHash {
    private val ISO_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun of(canonicalBody: String): String {
        val c = JSONObject(canonicalBody)
        // Fields are UUID/ISO/enum ASCII; refuse anything needing escapes (org.json and JS escape differently).
        fun str(v: String): String {
            require(v.all { it in ' '..'~' && it != '"' && it != '\\' }) { "unexpected character" }
            return "\"$v\""
        }
        fun uuid(key: String) = str(c.getString(key).lowercase())
        fun optUuid(key: String) = if (c.isNull(key)) "null" else uuid(key)
        fun time(key: String) = str(ISO_MILLIS.format(Instant.parse(c.getString(key)))) // Date#toISOString()
        // optionalPeakKmh rounds to cents; JS prints the shortest form, which is the stripped cent decimal.
        val peak = if (c.isNull("peak_kmh")) {
            "null"
        } else {
            BigDecimal.valueOf((c.getDouble("peak_kmh") * 100).roundToLong(), 2).stripTrailingZeros().toPlainString()
        }
        // Keys in canonicalJson order (sorted by UTF-16 code unit).
        val json = buildString {
            append("{\"accepted_points\":").append(c.getLong("accepted_points"))
            append(",\"anchor_id\":").append(uuid("anchor_id"))
            append(",\"cycle_id\":").append(optUuid("cycle_id"))
            append(",\"distance_m\":").append(c.getLong("distance_m"))
            append(",\"duration_s\":").append(c.getLong("duration_s"))
            append(",\"ended_at\":").append(time("ended_at"))
            append(",\"filter_version\":").append(str(c.getString("filter_version")))
            append(",\"gap_s\":").append(c.getLong("gap_s"))
            append(",\"peak_kmh\":").append(peak)
            append(",\"quality\":").append(str(c.getString("quality")))
            append(",\"source_id\":").append(uuid("source_id"))
            append(",\"started_at\":").append(time("started_at"))
            append(",\"trip_id\":").append(uuid("trip_id"))
            append('}')
        }
        return MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
