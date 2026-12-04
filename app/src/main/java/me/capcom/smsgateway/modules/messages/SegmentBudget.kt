package me.capcom.smsgateway.modules.messages

/**
 * Pure, conservative segment-budget policy. No I/O, scheduling, transport or clock reads.
 *
 * The caller must supply complete, trusted reservation history, including ambiguous
 * outcomes, and atomically persist accepted reservations before any external side effect.
 * The decision itself is NOT a durable reservation. No refund or pruning is performed here.
 */
internal object SegmentBudget {
    data class Reservation(val atMs: Long, val units: Long)

    sealed class Decision {
        data class Accepted(val reservation: Reservation) : Decision()
        object Exhausted : Decision()
        object ExceedsLimit : Decision()
        object Invalid : Decision()
    }

    /**
     * All recipients count toward the same budget. The input segment count must already
     * represent the actual prepared message. A reservation exactly at the lower time
     * boundary is still charged. Any future/invalid record fails closed.
     */
    fun reserve(
        history: List<Reservation>,
        limit: Int,
        periodMs: Long,
        nowMs: Long,
        segments: Int,
        recipients: Int,
    ): Decision {
        if (limit <= 0 || periodMs <= 0 || nowMs < 0 || segments <= 0 || recipients <= 0) {
            return Decision.Invalid
        }
        if (history.any { it.atMs < 0 || it.atMs > nowMs || it.units <= 0 }) {
            return Decision.Invalid
        }
        // Widen before multiplication; two positive Int operands fit in a Long.
        val requested = segments.toLong() * recipients.toLong()
        if (requested > limit.toLong()) return Decision.ExceedsLimit
        var remaining = limit.toLong() - requested
        val since = nowMs - periodMs
        for (reservation in history) {
            if (reservation.atMs < since) continue
            // Compare before subtraction to avoid overflow, even for malformed huge values.
            if (reservation.units > remaining) return Decision.Exhausted
            remaining -= reservation.units
        }
        return Decision.Accepted(Reservation(nowMs, requested))
    }
}
