# Delivery semantics (fork)

Applies from the dispatch-tracking change (Phase 2B, increment 1).

## Guarantee

**At most one hand-off to the Android SMS transport per recipient.** A crash, a worker
restart or a reboot never causes a recipient to be handed off again. When the gateway
cannot tell whether a hand-off happened, it reports `Unknown` and **never resends**.

Not guaranteed: exactly-once carrier delivery. The carrier, the radio stack or the
recipient's network can still lose or duplicate messages after the hand-off; the gateway
reports what Android tells it.

## Recipient states

| State | Meaning | Set by |
|---|---|---|
| `Pending` | Waiting to be sent | Enqueue |
| `Dispatching` *(internal)* | Durably recorded **immediately before** the hand-off | Dispatcher |
| `Processed` | Handed to the transport, no confirmation yet | Dispatcher |
| `Sent` / `Delivered` | Carrier/radio callbacks | Callbacks |
| `Failed` | Rejected before hand-off, or a failure callback. Final | Dispatcher, callbacks, TTL |
| `Cancelled` | Cancelled while `Pending` | API |
| `Unknown` | Outcome cannot be determined. **Never resent** | Recovery |

`Unknown` is set when:
- a recipient is found in `Dispatching` at worker start (the previous process stopped between
  the durable marker and the post-hand-off write), or
- a recipient stays `Processed` longer than the confirmation window (default 30 minutes)
  without a send callback. The send worker schedules its own wake-up for the earliest such
  expiry, so this does not depend on new messages arriving.

A late callback can still move `Unknown` to `Sent`, `Delivered` or `Failed`. Nothing ever
moves back to `Pending`. To send again, a client submits a **new** message with a new id
after its own reconciliation; the gateway has no retry flag, policy or endpoint for
ambiguous transmissions.

## Compatibility

| Surface | `Dispatching` | `Unknown` |
|---|---|---|
| Local API (`/messages`, `/messages/{id}`) default | `Processed` | `Processed` |
| Local API with `?extendedStates=true` | `Processed` | `Unknown` |
| Upstream/private server (`PATCH` state sync) | `Processed` | `Processed` |
| Webhooks | no event | no event (no new webhook type) |
| Database | stored as `Dispatching` | stored as `Unknown` |

`Processed` already means "handed off, no confirmation" for every existing client and
server, so the mapping never leads anyone to resubmit. The database schema is unchanged
(states are stored as text); downgrading to an older app build after `Dispatching` or
`Unknown` has been written is not supported.

Known limits of this increment:
- A `?state=Processed` filter on the local API does not return rows stored as `Unknown` or
  `Dispatching`.
- The confirmation window is a constant (30 minutes); making it a setting is a follow-up.
- Rate-limit accounting and priority handling are addressed in the next increment
  (emergency stop and limits).
