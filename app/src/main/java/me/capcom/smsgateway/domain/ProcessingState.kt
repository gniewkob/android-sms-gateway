// Modified by the gniewkob/android-sms-gateway fork (2026): added Dispatching and Unknown
// states for durable dispatch tracking (at most one hand-off per recipient).
// Upstream: capcom6/android-sms-gateway. Licensed under the Apache License 2.0.
package me.capcom.smsgateway.domain

/**
 * Message / recipient processing state. Persisted as the enum NAME (TEXT column), so adding
 * values needs no Room schema change; values must never be renamed.
 *
 * Fork additions:
 * - [Dispatching]: durably committed immediately BEFORE the hand-off to the Android SMS
 *   transport. A recipient found in this state after a restart may or may not have been
 *   handed off.
 * - [Unknown]: the gateway cannot tell whether the transmission happened (interrupted
 *   dispatch, or no send confirmation within the confirmation window). Never resent
 *   automatically; a late carrier callback may still move it to Sent/Delivered/Failed.
 *
 * Neither value is sent to the upstream server or to API clients that did not opt in;
 * see [ProcessingStateCompat].
 */
enum class ProcessingState {
    Pending,
    Cancelled,
    Processed,
    Sent,
    Delivered,
    Failed,
    Dispatching,
    Unknown,
}
