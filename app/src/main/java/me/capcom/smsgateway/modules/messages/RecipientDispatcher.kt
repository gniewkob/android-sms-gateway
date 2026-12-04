package me.capcom.smsgateway.modules.messages

import me.capcom.smsgateway.domain.ProcessingState

/**
 * Durable dispatch tracking (gniewkob/android-sms-gateway fork).
 *
 * Guarantees at most one hand-off to the Android SMS transport per recipient:
 *  1. `Dispatching` is committed through [MessageStateService] BEFORE [handOff] runs. The
 *     transition is only possible from `Pending`, so a recipient that is already
 *     `Dispatching`, `Unknown`, `Processed`, ... is skipped and never handed off again.
 *  2. If [handOff] throws an [Exception], the transport rejected the request synchronously
 *     and nothing was handed off: the recipient becomes `Failed`.
 *  3. After a successful hand-off the recipient becomes `Processed`. If a carrier callback
 *     already recorded `Sent`/`Delivered`/`Failed`, that write is a rejected no-op. If the
 *     write itself fails, the recipient stays `Dispatching` and [DispatchRecovery] later
 *     resolves it to `Unknown` - it is never reported as `Failed`, because it may have
 *     been sent.
 *  4. Anything that is not an [Exception] (process death, OOM, an [Error] in the
 *     transport) leaves the recipient `Dispatching`; recovery resolves it to `Unknown`.
 *
 * Before step 1 the [gate] is consulted with the number of hand-offs about to happen
 * (1, or every recipient of a batch). If it returns a [Hold] reason (emergency stop, quota
 * exhausted, outside configured work hours) nothing is written and nothing is handed off - the recipients simply stay
 * `Pending` and are picked up again once the hold is released. [Hold.ExceedsLimit] (a
 * batch larger than the whole limit, which could never be sent) fails the recipients
 * without any hand-off instead of blocking the queue.
 *
 * Exactly-once carrier delivery is NOT claimed.
 */
internal class RecipientDispatcher(
    private val machine: MessageStateService,
    private val gate: suspend (handOffs: Int) -> Hold? = { null },
) {
    enum class Hold {
        /** Persistent emergency stop is active. */
        EmergencyStop,

        /** Appliance is outside its configured work hours. */
        OutsideWorkHours,

        /** The configured sending limit for the current period has no room for these hand-offs. */
        Quota,

        /** More hand-offs in one batch than the whole configured limit allows. */
        ExceedsLimit,
    }

    sealed class Outcome {
        /** Handed to the transport. [persisted] is false when the Processed write failed. */
        data class HandedOff(val persisted: Boolean) : Outcome()

        /** Not handed off: the recipient was not `Pending` (already dispatched, cancelled, ...). */
        object Skipped : Outcome()

        /** Not handed off: the transport threw before accepting the request. */
        data class Rejected(val cause: Exception) : Outcome()

        /** Not handed off and nothing written: the [gate] holds sending. Recipient stays `Pending`. */
        data class Held(val reason: Hold) : Outcome()
    }

    /** Single recipient (SMS text, multipart text, data SMS). */
    suspend fun dispatch(messageId: String, phoneNumber: String, handOff: suspend () -> Unit): Outcome {
        gate(1)?.let { return Outcome.Held(it) }
        if (!machine.transitionRecipient(messageId, phoneNumber, ProcessingState.Dispatching)) {
            return Outcome.Skipped
        }

        try {
            handOff()
        } catch (e: Exception) {
            machine.transitionRecipient(
                messageId,
                phoneNumber,
                ProcessingState.Failed,
                "Not sent: " + (e.message ?: e.javaClass.simpleName)
            )
            return Outcome.Rejected(e)
        }

        return Outcome.HandedOff(persisted = markProcessed { machine.transitionRecipient(messageId, phoneNumber, ProcessingState.Processed) })
    }

    /**
     * All [recipients] of one message in a single hand-off (MMS). Every recipient must be
     * `Pending`, otherwise nothing is handed off ([Outcome.Skipped]).
     */
    suspend fun dispatchAll(messageId: String, recipients: Int, handOff: suspend () -> Unit): Outcome {
        when (val hold = gate(recipients)) {
            null -> Unit
            Hold.ExceedsLimit -> {
                val error = "Not sent: $recipients recipients exceed the configured sending limit"
                machine.transitionRecipients(messageId, ProcessingState.Failed, error)
                return Outcome.Rejected(IllegalStateException(error))
            }
            else -> return Outcome.Held(hold)
        }
        try {
            machine.transitionRecipients(messageId, ProcessingState.Dispatching)
        } catch (_: IllegalStateException) {
            return Outcome.Skipped
        }

        try {
            handOff()
        } catch (e: Exception) {
            machine.transitionRecipients(
                messageId,
                ProcessingState.Failed,
                "Not sent: " + (e.message ?: e.javaClass.simpleName)
            )
            return Outcome.Rejected(e)
        }

        return Outcome.HandedOff(persisted = markProcessed {
            machine.transitionRecipients(messageId, ProcessingState.Processed)
            true
        })
    }

    /**
     * Runs the post-hand-off Processed write. Returns false (recipient left `Dispatching`
     * or already advanced by a callback) instead of propagating, so that a persistence
     * error after a hand-off can never be turned into `Failed` by a caller's catch-all.
     */
    private suspend fun markProcessed(write: suspend () -> Boolean): Boolean = try {
        // A rejected (false) write after our own Dispatching means a callback already
        // recorded the real outcome - the state is persisted either way.
        write()
        true
    } catch (_: IllegalStateException) {
        // A callback already moved a recipient past Dispatching; the callback owns the state.
        true
    } catch (_: Exception) {
        false
    }
}
