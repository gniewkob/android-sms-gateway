package me.capcom.smsgateway.modules.messages

import me.capcom.smsgateway.data.dao.MessagesDao
import me.capcom.smsgateway.domain.ProcessingState

/**
 * Resolves ambiguous recipients to `Unknown` (gniewkob/android-sms-gateway fork).
 *
 * Must run while no dispatch is in progress in this process (callers hold the send mutex).
 * It only ever moves recipients FORWARD to `Unknown`; it never resets anything to
 * `Pending`, so an ambiguous transmission is never resent.
 *
 * - [recoverInterruptedDispatches]: `Dispatching` rows found when no dispatch is running
 *   were interrupted between the durable marker and the post-hand-off write (process
 *   death, reboot, persistence error). The SMS may or may not have been handed off.
 * - [expireUnconfirmed]: `Processed` rows that received no send confirmation within the
 *   confirmation window (e.g. the callback was lost in a reboot).
 *
 * A late carrier callback can still move `Unknown` to `Sent`/`Delivered`/`Failed`.
 */
internal class DispatchRecovery(
    private val dao: MessagesDao,
    private val machine: MessageStateService,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Result(val interrupted: Int, val unconfirmed: Int)

    suspend fun run(confirmationWindowMs: Long = DEFAULT_CONFIRMATION_WINDOW_MS): Result =
        Result(
            interrupted = recoverInterruptedDispatches(),
            unconfirmed = expireUnconfirmed(confirmationWindowMs),
        )

    suspend fun recoverInterruptedDispatches(): Int {
        var resolved = 0
        for (r in dao.selectRecipientsInState(ProcessingState.Dispatching.name)) {
            if (toUnknown(r.messageId, r.phoneNumber, ERROR_INTERRUPTED)) resolved++
        }
        return resolved
    }

    suspend fun expireUnconfirmed(confirmationWindowMs: Long): Int {
        require(confirmationWindowMs > 0) { "confirmation window must be positive" }
        val cutoff = clock() - confirmationWindowMs
        var resolved = 0
        for (r in dao.selectProcessedRecipientsBefore(cutoff)) {
            if (toUnknown(r.messageId, r.phoneNumber, ERROR_UNCONFIRMED)) resolved++
        }
        return resolved
    }

    private suspend fun toUnknown(messageId: String, phoneNumber: String, error: String): Boolean = try {
        // A death between the recipient write and the message-level sync can leave the
        // message stored as Pending with a Dispatching recipient. Sync first (Pending ->
        // Dispatching is allowed) so the message can follow the recipient to Unknown;
        // otherwise it would stay Pending and be selected by the worker forever.
        machine.syncMessageFromRecipients(messageId)
        machine.transitionRecipient(messageId, phoneNumber, ProcessingState.Unknown, error)
    } catch (_: IllegalArgumentException) {
        // Message deleted (retention) between the query and the transition.
        false
    }

    /**
     * When the next unconfirmed Processed recipient will exceed the confirmation window,
     * or null if there is none. Used to schedule a send-worker pass even when no new
     * messages arrive, so the expiry does not depend on new traffic.
     */
    fun nextExpiryAt(confirmationWindowMs: Long = DEFAULT_CONFIRMATION_WINDOW_MS): Long? =
        dao.earliestUnconfirmedProcessedAt()?.let { it + confirmationWindowMs + 1_000L }

    companion object {
        const val DEFAULT_CONFIRMATION_WINDOW_MS: Long = 30L * 60L * 1000L

        const val ERROR_INTERRUPTED =
            "Outcome unknown: dispatch was interrupted; the SMS may or may not have been sent. Not resent automatically."
        const val ERROR_UNCONFIRMED =
            "Outcome unknown: no send confirmation within the confirmation window. Not resent automatically."
    }
}
