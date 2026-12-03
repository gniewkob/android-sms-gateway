# ADR-0003 — MyDevil runtime and narrowed SMS gateway scope

Status: product direction accepted by owner on 2026-12-03; implementation
and provider capability verification pending.

Supersedes ADR-0001 only for hosting location and MVP scope.

## Decision

- MyDevil is the preferred runtime host; Mac mini is development/QA only.
- Reuse upstream private server if native process lifecycle and SSE
  are supported. Separate DEV database (MySQL/MariaDB), proxy TLS,
  outbound-only device connection, SSE-only notification mode.
- No custom dashboard, MCP server, multi-device fleet, or MMS feature
  expansion in the MVP. Basic health and queue status suffice.
- Retain authorization, approved purposes, limits, persistent stop,
  no automated retry of ambiguous outcomes and recovery requirements.
- No additional hosting or fallback to an always-on Mac mini by default.
- If the provider cannot support the intended runtime, assess a bounded
  polling alternative based on verified constraints, not speculation.

This ADR is not deployment authorization. Verify host constraints via
docs/MYDEVIL-DEV.md and both Android build profiles before implementation.
No production or actual carrier traffic. No secrets in repository.
