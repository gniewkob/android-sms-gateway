# ADR-0001 — Appliance transport

| | |
|---|---|
| Status | **Proposed** (2026-12-03). Becomes Accepted when the owner approves this PR. |
| Decides | How client applications reach the appliance and how traffic to the phone is protected |
| Supersedes | ARCHITECTURE.md §5 of the Phase 1 draft (native TLS endpoint as preferred default) |

**Update (2026-12-03):** hosting and MVP scope are superseded by [ADR-0003](0003-mydevil-runtime.md). Mac mini is development/QA only; MyDevil is the preferred runtime subject to provider verification. The transport decision remains outbound HTTPS/SSE.

## Context

Constraints from the product decisions (2026-12-03):

- No public Android API exposure.
- No mandatory Firebase or upstream cloud dependency in the Appliance variant.
- Secure transport, autonomous recovery, monitoring and an operational dashboard are MVP.
- Sending restricted to authorized applications, approved purposes and quotas.
- Do not commit to a custom Android TLS implementation.
- Infrastructure available: a Mac mini (owner-operated) and MyDevil shared hosting.
- Avoid unnecessary infrastructure; prefer the simplest maintainable option.

Facts about upstream, established for this decision:

- Upstream already supports a **Private Server** mode. The phone connects outbound to a
  self-hosted server (`android-sms-gateway/server`, Go), which exposes the same third-party
  REST API as the public cloud. Sources: <https://docs.sms-gate.app/getting-started/private-server/>,
  <https://docs.sms-gate.app/features/private-server/>.
- The app can wake via **SSE only**, in which case no push service is used; the default
  private-server setup otherwise relays push notifications through the public upstream
  server and FCM. Source: <https://railway.com/deploy/smsgate> (deployment template notes),
  app code `modules/gateway/GatewaySettings.kt:11-13` (`NotificationChannel.SSE_ONLY`).
- In private mode, device registration requires a private token. Source:
  <https://awesome.ecosyste.ms/projects/github.com%2Fandroid-sms-gateway%2Fserver> (server README mirror).
- A self-hostable web dashboard exists (`android-sms-gateway/web-dashboard`) that works
  against a private server. Source: <https://docs.sms-gate.app/services/web-dashboard/>.

These are documentation facts. **None has been runtime-validated by this project.**

## Options

**A. Private encrypted network.** Keep the phone's local HTTP API, bind it only to a
WireGuard (or Tailscale/Headscale) interface; clients reach it over the tunnel.

**B. Device-initiated outbound HTTPS to a self-hosted backend.** Run the upstream private
server on the Mac mini behind a standard TLS reverse proxy; the phone runs in private mode
with `SSE_ONLY`; clients call the backend, never the phone. Local API disabled in the
appliance flavor.

**C. Native Android HTTPS endpoint.** TLS terminated inside the app (Ktor/Netty with a
Keystore-backed key), clients pin the certificate.

## Evaluation

Scale: ++ strong, + adequate, − weak, −− poor.

| Criterion | A. Private network | B. Outbound HTTPS + backend | C. Native HTTPS on phone |
|---|---|---|---|
| No public Android API exposure | + (only on tunnel; phone still listens) | **++ (phone has no listening API)** | − (phone listens; exposure depends on network) |
| Security of transport | ++ (WireGuard) | ++ (standard TLS at a mature reverse proxy, real certificates) | − (custom key handling, self-signed pinning, Netty TLS upgrade needed first) |
| Authorized apps, purposes, quotas | − (must be built in the app) | + (backend has users/tokens; quotas to be verified, device-side limits still required) | − (must be built in the app) |
| Operational dashboard | − (build one) | **++ (upstream web dashboard, self-hostable)** | − (build one) |
| Cloud independence | + (WireGuard self-hosted; Tailscale adds a SaaS control plane unless Headscale) | + **only with `SSE_ONLY`** and Firebase removed from the flavor; must be proven by network capture | ++ |
| New app code | Small (bind address) | **Smallest** (existing upstream mode; flavor work already planned) | Largest |
| New infrastructure | VPN hub + client config on every client | Backend + database + reverse proxy on the Mac mini | None |
| Autonomous recovery | Depends on Android always-on VPN staying up | Phone reconnects outbound; SSE reconnect logic exists upstream | Simple |
| Upstream compatibility | ++ | **++ (uses upstream server and client API as is)** | − (fork-only TLS code in a hot file) |
| Mac mini fit | Hub (needs reachable UDP port or LAN) | Hosts backend (Docker or native Go binary); reachable from the phone's network | Not needed |
| MyDevil fit | Not suitable as WireGuard hub (shared hosting, no kernel/network control — **to verify**) | Possible host for the backend **if** it allows a long-running Go process, a reserved port and long-lived SSE through its proxy — **all to verify** | Not needed |

## Decision

**Option B**, with these conditions:

1. Backend: upstream private server, hosted on the **Mac mini**, behind a standard
   TLS-terminating reverse proxy with a real certificate. MyDevil is not in the MVP data
   path until its capabilities are verified; it may later host the dashboard or a fallback.
2. Phone: appliance flavor, private mode, notification channel `SSE_ONLY`, Firebase not
   linked (roadmap R2-1), local API disabled. The phone opens outbound connections only.
3. If the phone cannot reach the Mac mini directly (different site, NAT), add **Option A
   as the network layer only** (WireGuard between phone and Mac mini) — still no inbound
   API on the phone. This does not reintroduce the local API.
4. Device-side protections stay mandatory regardless of the backend: emergency stop,
   sending limits independent of priority, `Unknown` handling, no automated retries.
5. Option C is rejected for the MVP.

## Consequences

- No custom Android TLS work. Phase 1 roadmap item R2-3 changes from "TLS in Ktor" to
  "enable private mode + SSE_ONLY in the appliance flavor and disable the local API".
- A backend and its database become part of the appliance and need backup, monitoring and
  patching on the Mac mini. This is the main operational cost of the decision.
- Delivery-reliability work (Phase 2B) applies to both modes because both use
  `MessagesService`. The `Unknown` state must also be representable in the device→server
  wire protocol; compatibility with the upstream server must be checked before it is sent
  over the wire (Phase 2B design note).
- Authorization by application, purpose and quota must be confirmed against the upstream
  server's capabilities; whatever it lacks is enforced on the device.

## Verification required before Accepted → Implemented

| # | Check | Evidence |
|---|---|---|
| V1 | Private server runs on the Mac mini (Docker or native) with a reverse proxy and real certificate | Deployment notes, health endpoint output |
| V2 | App in private mode + `SSE_ONLY` makes **no** connection to Firebase, Google or `*.sms-gate.app` | Emulator network capture, APK SHA-256 |
| V3 | Server in private mode with SSE-only devices sends no push relay traffic upstream | Server-side capture or logs |
| V4 | Web dashboard works against the private server | Screenshot/log from emulator test |
| V5 | Quota and per-application controls available in the server, or gap list | Short capability note |
| V6 | MyDevil: long-running process, reserved port, SSE through proxy | Answer from MyDevil documentation or support (only if MyDevil is wanted in the data path) |
