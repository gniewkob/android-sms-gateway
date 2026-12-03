package me.capcom.smsgateway.domain

import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Test

/** Wire compatibility of the fork-only states (gniewkob/android-sms-gateway fork). */
class ProcessingStateCompatTest {

    private val upstreamStates = listOf(
        ProcessingState.Pending,
        ProcessingState.Cancelled,
        ProcessingState.Processed,
        ProcessingState.Sent,
        ProcessingState.Delivered,
        ProcessingState.Failed,
    )

    @Test
    fun serverNeverReceivesForkOnlyStates() {
        ProcessingState.values().forEach { state ->
            val wire = ProcessingStateCompat.forServer(state)
            assert(wire in upstreamStates) { "$state mapped to $wire" }
        }
        assertEquals(ProcessingState.Processed, ProcessingStateCompat.forServer(ProcessingState.Dispatching))
        assertEquals(ProcessingState.Processed, ProcessingStateCompat.forServer(ProcessingState.Unknown))
    }

    @Test
    fun upstreamStatesPassThroughUnchanged() {
        upstreamStates.forEach {
            assertEquals(it, ProcessingStateCompat.forServer(it))
            assertEquals(it, ProcessingStateCompat.forLocalApi(it, extendedStates = false))
            assertEquals(it, ProcessingStateCompat.forLocalApi(it, extendedStates = true))
        }
    }

    @Test
    fun ambiguousStatesAreNeverReportedAsPendingOrFailed() {
        listOf(ProcessingState.Dispatching, ProcessingState.Unknown).forEach { state ->
            listOf(
                ProcessingStateCompat.forServer(state),
                ProcessingStateCompat.forLocalApi(state, false),
                ProcessingStateCompat.forLocalApi(state, true),
            ).forEach { wire ->
                assert(wire != ProcessingState.Pending && wire != ProcessingState.Failed) { "$state -> $wire" }
            }
        }
    }

    @Test
    fun localApiExposesUnknownOnlyOnOptIn() {
        assertEquals(ProcessingState.Processed, ProcessingStateCompat.forLocalApi(ProcessingState.Unknown, false))
        assertEquals(ProcessingState.Unknown, ProcessingStateCompat.forLocalApi(ProcessingState.Unknown, true))
        assertEquals(ProcessingState.Processed, ProcessingStateCompat.forLocalApi(ProcessingState.Dispatching, true))
    }

    @Test
    fun historyKeepsEarliestTimestampWhenStatesCollapse() {
        val history = linkedMapOf(
            ProcessingState.Pending to Date(1_000),
            ProcessingState.Dispatching to Date(2_000),
            ProcessingState.Processed to Date(3_000),
            ProcessingState.Unknown to Date(9_000),
        )

        val mapped = ProcessingStateCompat.mapHistory(history, ProcessingStateCompat::forServer)

        assertEquals(mapOf(ProcessingState.Pending to Date(1_000), ProcessingState.Processed to Date(2_000)), mapped)
    }
}
