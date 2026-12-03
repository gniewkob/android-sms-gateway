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

## Emergency stop

Setting `messages.emergency_stop` (local `PATCH /settings`, or settings synced from the
backend) halts every hand-off to the SMS transport:

- Stored in the app's preferences, so it stays active after process death and reboot.
- Checked by the send worker before every message and, as defence in depth, by the
  dispatcher immediately before each `Dispatching` write. A held recipient is not written
  at all and stays `Pending`.
- Visible in `/health` as `messages:emergency_stop` (`warn`, value `1`) while active.
- Releasing it (`false`) through the settings API kicks the send worker; held messages
  request an immediate worker pass without an app restart; actual execution is subject to Android scheduling and sending controls. Invalid values are rejected (they never release the stop).
- It does not cancel, fail or expire anything by itself; TTLs keep running.

## Sending limit

- The configured limit (`limit_period`, `limit_value`) applies to **every** message
  regardless of priority. Upstream exempted expedited messages (priority ≥ 100); the fork
  does not. Priority still decides the order, and expedited messages still skip the random
  send interval and work hours (work hours are a schedule, not a limit; owner decision
  pending).
- The limit counts **hand-offs per recipient** (one `Dispatching` record each), never less
  than the upstream per-message count, so a message to many recipients cannot exceed it.
- The dispatcher checks the limit before every recipient; if it is exhausted mid-message,
  the remaining recipients stay `Pending` and the worker waits until the window has room.
- A batch hand-off (MMS) needs room for all its recipients at once. A batch larger than
  the whole limit can never be sent and fails without any hand-off.
- The worker re-reads the settings at least once a minute while waiting, so a changed or
  disabled limit, or an emergency stop, takes effect within about a minute.
