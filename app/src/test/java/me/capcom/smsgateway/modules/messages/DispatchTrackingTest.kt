package me.capcom.smsgateway.modules.messages

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.modules.events.EventBus
import me.capcom.smsgateway.modules.messages.events.MessageStateChangedEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Crash-boundary tests for durable dispatch tracking (gniewkob/android-sms-gateway fork).
 *
 * The Android SMS transport is replaced by [FakeSmsTransport], which records every
 * accepted hand-off. A process death is simulated with [SimulatedProcessDeath] (an Error,
 * so it escapes the dispatcher exactly like a kill would leave the code), after which a
 * "restarted process" (new MessageStateService and dispatcher on the SAME persisted dao)
 * runs [DispatchRecovery] and the send loop again.
 *
 * Invariant checked throughout: no recipient is ever handed to the transport twice.
 * Phone numbers are synthetic (ITU/Ofcom drama range).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class DispatchTrackingTest {

    private class SimulatedProcessDeath : Error("simulated process death")

    private class FakeSmsTransport {
        val handOffs = mutableListOf<Pair<String, String>>()

        /** Runs before the hand-off is recorded; throw here to model rejection or death before hand-off. */
        var beforeHandOff: suspend (id: String, phone: String) -> Unit = { _, _ -> }

        /** Runs after the hand-off is recorded; throw here to model death after hand-off. */
        var afterHandOff: suspend (id: String, phone: String) -> Unit = { _, _ -> }

        suspend fun send(id: String, phone: String) {
            beforeHandOff(id, phone)
            handOffs += id to phone
            afterHandOff(id, phone)
        }

        fun count(id: String, phone: String) = handOffs.count { it == id to phone }
    }

    private class Process(val machine: MessageStateService) {
        val dispatcher = RecipientDispatcher(machine)
    }

    private class Harness(
        val dao: FakeMessagesDao,
        val transport: FakeSmsTransport,
        val events: MutableList<MessageStateChangedEvent>,
        var process: Process,
        private val bus: EventBus,
    ) {
        /** New process on the same persisted data (fresh locks, fresh service objects). */
        fun restart() {
            process = Process(MessageStateService(dao, bus))
        }

        fun recovery(clock: () -> Long = System::currentTimeMillis) =
            DispatchRecovery(dao, process.machine, clock)

        /**
         * One worker pass over a message, like MessagesService.sendSMS: every recipient is
         * offered to the dispatcher (it skips non-Pending ones). Returns false if the
         * "process" died during the pass.
         */
        suspend fun sendPass(id: String, phones: List<String>): Boolean {
            for (phone in phones) {
                try {
                    process.dispatcher.dispatch(id, phone) { transport.send(id, phone) }
                } catch (_: SimulatedProcessDeath) {
                    return false
                }
            }
            return true
        }
    }

    private fun TestScope.harness(): Harness {
        val dao = FakeMessagesDao()
        val bus = EventBus()
        val events = mutableListOf<MessageStateChangedEvent>()
        backgroundScope.launch { bus.collect<MessageStateChangedEvent> { events += it } }
        runCurrent()
        return Harness(dao, FakeSmsTransport(), events, Process(MessageStateService(dao, bus)), bus)
    }

    private val r1 = "+447700900101"
    private val r2 = "+447700900102"
    private val r3 = "+447700900103"

    //#region Normal path
    @Test
    fun handOffHappensOnceAndRecipientBecomesProcessed() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))

        assertTrue(h.sendPass("m1", listOf(r1)))
        runCurrent()

        assertEquals(1, h.transport.count("m1", r1))
        assertEquals(ProcessingState.Processed, h.dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Processed, h.dao.storedState("m1"))
        // Dispatching was durably recorded before Processed
        val history = h.dao.recipientHistory.filter { it.messageId == "m1" }.map { it.state }
        assertEquals(listOf(ProcessingState.Dispatching, ProcessingState.Processed), history)
        // Dispatching is internal: only the Processed event is emitted
        assertEquals(listOf(ProcessingState.Processed), h.events.map { it.state })
    }

    @Test
    fun markerIsCommittedBeforeTheTransportIsCalled() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        var stateSeenByTransport: ProcessingState? = null
        h.transport.beforeHandOff = { id, phone -> stateSeenByTransport = h.dao.recipientState(id, phone) }

        h.sendPass("m1", listOf(r1))

        assertEquals(ProcessingState.Dispatching, stateSeenByTransport)
    }

    @Test
    fun secondPassInTheSameProcessNeverHandsOffAgain() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))

        h.sendPass("m1", listOf(r1))
        h.sendPass("m1", listOf(r1))

        assertEquals(1, h.transport.count("m1", r1))
    }
    //#endregion

    //#region Crash boundaries
    @Test
    fun deathAfterHandOffBeforePersistIsRecoveredAsUnknownAndNeverResent() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.transport.afterHandOff = { _, _ -> throw SimulatedProcessDeath() }

        assertFalse("process must die mid-dispatch", h.sendPass("m1", listOf(r1)))
        assertEquals(ProcessingState.Dispatching, h.dao.recipientState("m1", r1))

        // restart: recovery runs before any sending, then the worker passes again
        h.transport.afterHandOff = { _, _ -> }
        h.restart()
        val result = h.recovery().run()
        h.sendPass("m1", listOf(r1))
        h.restart()
        h.recovery().run()
        h.sendPass("m1", listOf(r1))
        runCurrent()

        assertEquals(1, result.interrupted)
        assertEquals("exactly one hand-off across restarts", 1, h.transport.count("m1", r1))
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r1))
        assertEquals(DispatchRecovery.ERROR_INTERRUPTED, h.dao.recipients.getValue("m1" to r1).error)
        assertEquals(ProcessingState.Unknown, h.dao.storedState("m1"))
        assertNotEquals("never reset to Pending", ProcessingState.Pending, h.dao.storedState("m1"))
        assertTrue(h.events.any { it.state == ProcessingState.Unknown && it.phoneNumbers == setOf(r1) })
    }

    @Test
    fun deathAfterMarkerBeforeHandOffIsAlsoUnknownAndNotSent() = runTest {
        // Conservative by design: the gateway cannot tell this case from the previous one.
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.transport.beforeHandOff = { _, _ -> throw SimulatedProcessDeath() }

        assertFalse(h.sendPass("m1", listOf(r1)))
        h.transport.beforeHandOff = { _, _ -> }
        h.restart()
        h.recovery().run()
        h.sendPass("m1", listOf(r1))

        assertEquals(0, h.transport.count("m1", r1))
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r1))
    }

    @Test
    fun transportRejectionBeforeHandOffIsFailedNotUnknown() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.transport.beforeHandOff = { _, _ -> throw IllegalArgumentException("synthetic rejection") }

        assertTrue(h.sendPass("m1", listOf(r1)))
        h.restart()
        val result = h.recovery().run()

        assertEquals(0, h.transport.count("m1", r1))
        assertEquals(ProcessingState.Failed, h.dao.recipientState("m1", r1))
        assertEquals(0, result.interrupted)
    }

    @Test
    fun multiRecipientDeathResendsOnlyRecipientsThatWereNeverDispatched() = runTest {
        val h = harness()
        h.dao.seed(
            "m1",
            seedRecipients = listOf(r1 to ProcessingState.Pending, r2 to ProcessingState.Pending, r3 to ProcessingState.Pending)
        )
        h.transport.afterHandOff = { _, phone -> if (phone == r2) throw SimulatedProcessDeath() }

        assertFalse(h.sendPass("m1", listOf(r1, r2, r3)))
        // while r3 is still Pending the message stays eligible for the worker
        assertEquals(ProcessingState.Pending, h.dao.get("m1")?.state)

        h.transport.afterHandOff = { _, _ -> }
        h.restart()
        h.recovery().run()
        assertTrue(h.sendPass("m1", listOf(r1, r2, r3)))

        assertEquals(1, h.transport.count("m1", r1))
        assertEquals(1, h.transport.count("m1", r2))
        assertEquals(1, h.transport.count("m1", r3))
        assertEquals(ProcessingState.Processed, h.dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r2))
        assertEquals(ProcessingState.Processed, h.dao.recipientState("m1", r3))
        assertNotEquals(ProcessingState.Pending, h.dao.storedState("m1"))
    }

    @Test
    fun dispatchAllDeathAfterHandOffMakesEveryRecipientUnknown() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending, r2 to ProcessingState.Pending))
        var handOffs = 0

        try {
            h.process.dispatcher.dispatchAll("m1", 2) {
                handOffs++
                throw SimulatedProcessDeath()
            }
        } catch (_: SimulatedProcessDeath) {
        }
        h.restart()
        h.recovery().run()
        val second = h.process.dispatcher.dispatchAll("m1", 2) { handOffs++ }

        assertEquals(1, handOffs)
        assertEquals(RecipientDispatcher.Outcome.Skipped, second)
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r2))
    }

    @Test
    fun dispatchAllRejectionMarksAllRecipientsFailed() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending, r2 to ProcessingState.Pending))

        val outcome = h.process.dispatcher.dispatchAll("m1", 2) { throw IllegalStateException("synthetic rejection") }

        assertTrue(outcome is RecipientDispatcher.Outcome.Rejected)
        assertEquals(ProcessingState.Failed, h.dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Failed, h.dao.recipientState("m1", r2))
    }
    //#endregion

    //#region Callbacks: concurrency, late and repeated
    @Test
    fun sentCallbackArrivingBeforeTheProcessedWriteWins() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.transport.afterHandOff = { id, phone ->
            // the carrier callback is processed while the dispatcher is still inside handOff
            h.process.machine.transitionRecipient(id, phone, ProcessingState.Sent)
        }

        var outcome: RecipientDispatcher.Outcome? = null
        outcome = h.process.dispatcher.dispatch("m1", r1) { h.transport.send("m1", r1) }

        assertEquals(RecipientDispatcher.Outcome.HandedOff(persisted = true), outcome)
        assertEquals(ProcessingState.Sent, h.dao.recipientState("m1", r1))
    }

    @Test
    fun lateCallbacksMayResolveUnknownToRealOutcomes() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Dispatching))
        h.recovery().run()
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r1))

        assertTrue(h.process.machine.transitionRecipient("m1", r1, ProcessingState.Sent))
        assertFalse("repeated Sent is a no-op", h.process.machine.transitionRecipient("m1", r1, ProcessingState.Sent))
        assertTrue(h.process.machine.transitionRecipient("m1", r1, ProcessingState.Delivered))
        assertFalse("Sent after Delivered is ignored", h.process.machine.transitionRecipient("m1", r1, ProcessingState.Sent))
        runCurrent()

        assertEquals(ProcessingState.Delivered, h.dao.recipientState("m1", r1))
        assertEquals(
            listOf(ProcessingState.Unknown, ProcessingState.Sent, ProcessingState.Delivered),
            h.events.map { it.state }
        )
    }

    @Test
    fun lateFailureCallbackAfterUnknownIsRecordedAndTerminal() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Unknown))

        assertTrue(h.process.machine.transitionRecipient("m1", r1, ProcessingState.Failed, "carrier error"))
        assertFalse(h.process.machine.transitionRecipient("m1", r1, ProcessingState.Delivered))
        assertEquals(ProcessingState.Failed, h.dao.recipientState("m1", r1))
    }

    @Test
    fun unknownCanNeverBeDispatchedOrCancelled() = runTest {
        val h = harness()
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Unknown))

        val outcome = h.process.dispatcher.dispatch("m1", r1) { h.transport.send("m1", r1) }
        val cancel = runCatching { h.process.machine.transitionRecipients("m1", ProcessingState.Cancelled) }

        assertEquals(RecipientDispatcher.Outcome.Skipped, outcome)
        assertEquals(0, h.transport.handOffs.size)
        assertTrue(cancel.exceptionOrNull() is IllegalStateException)
    }
    //#endregion

    //#region Recovery
    @Test
    fun unconfirmedProcessedBecomesUnknownAfterTheWindowOnly() = runTest {
        val h = harness()
        h.dao.seed("old", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.dao.seed("sent", seedRecipients = listOf(r2 to ProcessingState.Pending))
        h.sendPass("old", listOf(r1))
        h.sendPass("sent", listOf(r2))
        h.process.machine.transitionRecipient("sent", r2, ProcessingState.Sent)
        val window = DispatchRecovery.DEFAULT_CONFIRMATION_WINDOW_MS

        val early = h.recovery { System.currentTimeMillis() + window - 60_000 }.run()
        assertEquals(0, early.unconfirmed)
        assertEquals(ProcessingState.Processed, h.dao.recipientState("old", r1))

        val late = h.recovery { System.currentTimeMillis() + window + 60_000 }.run()
        assertEquals(1, late.unconfirmed)
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("old", r1))
        assertEquals(DispatchRecovery.ERROR_UNCONFIRMED, h.dao.recipients.getValue("old" to r1).error)
        assertEquals("confirmed recipients are untouched", ProcessingState.Sent, h.dao.recipientState("sent", r2))
    }

    @Test
    fun legacyProcessedRowWithoutHistoryFallsBackToMessageTimestamps() = runTest {
        val h = harness()
        // seeded directly as Processed (no history row), createdAt = 1_000 ms epoch
        h.dao.seed("legacy", ProcessingState.Processed, listOf(r1 to ProcessingState.Processed))

        val result = h.recovery().run()

        assertEquals(1, result.unconfirmed)
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("legacy", r1))
    }

    @Test
    fun recoveryIsIdempotentAndNeverTouchesPendingOrFinalStates() = runTest {
        val h = harness()
        h.dao.seed(
            "m1",
            seedRecipients = listOf(
                r1 to ProcessingState.Dispatching,
                r2 to ProcessingState.Pending,
                r3 to ProcessingState.Delivered,
            )
        )

        val first = h.recovery().run()
        val second = h.recovery().run()

        assertEquals(1, first.interrupted)
        assertEquals(0, second.interrupted)
        assertEquals(ProcessingState.Unknown, h.dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Pending, h.dao.recipientState("m1", r2))
        assertEquals(ProcessingState.Delivered, h.dao.recipientState("m1", r3))
        // r2 is still Pending, so the message stays eligible for sending r2 only
        assertEquals(ProcessingState.Pending, h.dao.get("m1")?.state)
    }

    /** Pending-aware fake that fails instead of hanging if getPending would loop forever. */
    private class LoopGuardDao : FakeMessagesDao() {
        var pendingQueries = 0
        override fun getPendingLifo(now: java.util.Date): me.capcom.smsgateway.data.entities.MessageWithRecipients? {
            if (++pendingQueries > 50) throw AssertionError("getPending is looping on the same row")
            val message = messages.values.firstOrNull { it.state == ProcessingState.Pending } ?: return null
            return me.capcom.smsgateway.data.entities.MessageWithRecipients(
                message, recipients.values.filter { it.messageId == message.id }
            )
        }
    }

    @Test
    fun deathBetweenRecipientMarkerAndMessageSyncDoesNotBlockTheQueue() = runTest {
        // Process died after updateRecipientState(Dispatching) committed but before the
        // message-level sync: message still stored Pending, recipient Dispatching.
        val dao = LoopGuardDao()
        dao.seed("m1", ProcessingState.Pending, listOf(r1 to ProcessingState.Dispatching))
        val machine = MessageStateService(dao, EventBus())

        DispatchRecovery(dao, machine).run()
        val next = MessagesRepository(dao, machine).getPending(MessagesSettings.ProcessingOrder.LIFO)

        assertEquals(ProcessingState.Unknown, dao.recipientState("m1", r1))
        assertEquals(ProcessingState.Unknown, dao.storedState("m1"))
        assertEquals("queue is not blocked", null, next)
    }

    @Test
    fun nextExpiryIsTheEarliestUnconfirmedProcessedPlusTheWindow() = runTest {
        val h = harness()
        assertEquals(null, h.recovery().nextExpiryAt())
        h.dao.seed("m1", seedRecipients = listOf(r1 to ProcessingState.Pending))
        h.sendPass("m1", listOf(r1))
        val processedAt = h.dao.recipientHistory.first { it.state == ProcessingState.Processed }.updatedAt

        assertEquals(
            processedAt + DispatchRecovery.DEFAULT_CONFIRMATION_WINDOW_MS + 1_000L,
            h.recovery().nextExpiryAt()
        )

        h.process.machine.transitionRecipient("m1", r1, ProcessingState.Sent)
        assertEquals("confirmed: nothing to expire", null, h.recovery().nextExpiryAt())
    }

    @Test
    fun recoveryToleratesMessagesDeletedConcurrently() = runTest {
        val h = harness()
        h.dao.seed("gone", seedRecipients = listOf(r1 to ProcessingState.Dispatching))
        h.dao.messages.remove("gone") // retention deleted the message, recipient row lingers in the fake

        val result = h.recovery().run()

        assertEquals(0, result.interrupted)
    }
    //#endregion
}
