package me.capcom.smsgateway.modules.messages

import org.junit.Assert.*
import org.junit.Test

class SegmentBudgetTest {
    private val now = 100_000L
    private val period = 60_000L

    private fun reserve(
        history: List<SegmentBudget.Reservation> = emptyList(),
        limit: Int = 6,
        segments: Int = 3,
        recipients: Int = 2,
        at: Long = now,
        window: Long = period,
    ) = SegmentBudget.reserve(history, limit, window, at, segments, recipients)

    @Test fun exactBudgetChargesSegmentsForEveryRecipient() {
        val result = reserve() as SegmentBudget.Decision.Accepted
        assertEquals(6L, result.reservation.units)
        assertEquals(now, result.reservation.atMs)
    }

    @Test fun oneUnitOverRemainingBudgetIsHeld() {
        assertEquals(SegmentBudget.Decision.Exhausted,
            reserve(listOf(SegmentBudget.Reservation(now - 1, 1))))
    }

    @Test fun requestLargerThanTotalBudgetIsRejected() {
        assertEquals(SegmentBudget.Decision.ExceedsLimit, reserve(limit = 5))
        assertEquals(SegmentBudget.Decision.ExceedsLimit,
            reserve(limit = Int.MAX_VALUE, segments = Int.MAX_VALUE, recipients = Int.MAX_VALUE))
    }

    @Test fun rollingWindowUsesInclusiveLowerBoundary() {
        assertEquals(SegmentBudget.Decision.Exhausted,
            reserve(listOf(SegmentBudget.Reservation(now - period, 6))))
        assertTrue(reserve(listOf(SegmentBudget.Reservation(now - period - 1, 6)))
            is SegmentBudget.Decision.Accepted)
    }

    @Test fun clockRollbackAndCorruptHistoryFailClosed() {
        assertEquals(SegmentBudget.Decision.Invalid,
            reserve(listOf(SegmentBudget.Reservation(now + 1, 1))))
        assertEquals(SegmentBudget.Decision.Invalid,
            reserve(listOf(SegmentBudget.Reservation(now - 1, 0))))
        assertEquals(SegmentBudget.Decision.Invalid,
            reserve(listOf(SegmentBudget.Reservation(-1, 1))))
    }

    @Test fun invalidRequestOrPolicyFailsClosed() {
        assertEquals(SegmentBudget.Decision.Invalid, reserve(segments = 0))
        assertEquals(SegmentBudget.Decision.Invalid, reserve(recipients = -1))
        assertEquals(SegmentBudget.Decision.Invalid, reserve(limit = 0))
        assertEquals(SegmentBudget.Decision.Invalid, reserve(window = 0))
        assertEquals(SegmentBudget.Decision.Invalid, reserve(at = -1))
    }

    @Test fun ambiguousReservationsRemainChargedUntilExpiry() {
        val first = reserve() as SegmentBudget.Decision.Accepted
        val history = listOf(first.reservation)
        assertEquals(SegmentBudget.Decision.Exhausted,
            reserve(history, segments = 1, recipients = 1, at = now + 1))
        assertTrue(reserve(history, at = now + period + 1) is SegmentBudget.Decision.Accepted)
    }

    @Test fun hugeHistoryCannotOverflowIntoAllowance() {
        assertEquals(SegmentBudget.Decision.Exhausted, reserve(listOf(
            SegmentBudget.Reservation(now, Long.MAX_VALUE),
            SegmentBudget.Reservation(now, Long.MAX_VALUE)
        )))
    }

    @Test fun longerPolicyWindowCanStillAccountForEarlierReservations() {
        val history = listOf(SegmentBudget.Reservation(now - period - 1, 6))
        assertTrue(reserve(history) is SegmentBudget.Decision.Accepted)
        assertEquals(SegmentBudget.Decision.Exhausted, reserve(history, window = period * 2))
    }
}
