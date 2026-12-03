package me.capcom.smsgateway.domain

import java.util.Date

/**
 * Compatibility mapping for the fork-only states [ProcessingState.Dispatching] and
 * [ProcessingState.Unknown] (gniewkob/android-sms-gateway fork).
 *
 * The upstream server and existing API clients only know the original six values. Both
 * fork states mean "may have been handed to the SMS transport, no confirmation", which is
 * exactly what [ProcessingState.Processed] already means on the wire. Mapping to
 * Processed - never to Pending or Failed - guarantees that no client or server is led to
 * re-submit an ambiguous transmission.
 */
object ProcessingStateCompat {

    /** State as reported to the upstream gateway server (fixed vocabulary). */
    fun forServer(state: ProcessingState): ProcessingState = when (state) {
        ProcessingState.Dispatching, ProcessingState.Unknown -> ProcessingState.Processed
        else -> state
    }

    /**
     * State as reported by the local REST API. [ProcessingState.Unknown] is exposed only
     * when the client opted in with `extendedStates=true`; [ProcessingState.Dispatching]
     * is internal and always reported as Processed.
     */
    fun forLocalApi(state: ProcessingState, extendedStates: Boolean): ProcessingState = when (state) {
        ProcessingState.Dispatching -> ProcessingState.Processed
        ProcessingState.Unknown -> if (extendedStates) ProcessingState.Unknown else ProcessingState.Processed
        else -> state
    }

    /**
     * Maps the keys of a state-history map; when several states collapse onto one key the
     * earliest timestamp is kept (the moment the collapsed state was first reached).
     */
    fun mapHistory(
        history: Map<ProcessingState, Date>,
        mapper: (ProcessingState) -> ProcessingState,
    ): Map<ProcessingState, Date> {
        val result = linkedMapOf<ProcessingState, Date>()
        for ((state, at) in history) {
            val key = mapper(state)
            val existing = result[key]
            if (existing == null || at.before(existing)) {
                result[key] = at
            }
        }
        return result
    }
}
