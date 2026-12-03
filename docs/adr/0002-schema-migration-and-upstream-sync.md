# ADR-0002 — Schema migration and upstream synchronisation

| | |
|---|---|
| Status | Proposed (2026-12-03) |
| Context | Thin fork of `capcom6/android-sms-gateway`; Room database `AppDatabase` at **version 25** at the baseline; upstream keeps adding migrations |

## Problem

Room requires a single, increasing schema version per database. If the fork and upstream
both add "version 26" with different contents, users cannot move between builds, and
every upstream sync becomes a migration conflict.

## Decision

### Schema

1. **The fork never bumps `AppDatabase.version` on its own.** The main database's version
   and exported schemas (`app/schemas/.../AppDatabase/*.json`) stay identical to upstream.
2. **Prefer designs that need no schema change.** Example: message and recipient states are
   stored as `TEXT` enum names, so new states (`Dispatching`, `Unknown`) need no migration.
   Timestamps per state already exist in the `RecipientState` / `MessageState` history
   tables.
3. A schema change that is generally useful is **proposed upstream first** and only
   adopted when it is merged upstream with its upstream version number.
4. A fork-only persistent structure goes into a **separate fork-owned Room database**
   (e.g. `appliance.db`, its own version line starting at 1, its own exported schemas).
   Cross-database consistency is handled in code; no foreign keys across databases.
5. **Forward-only.** Downgrading an appliance build to an older build is not supported once
   new enum values may have been written; this is documented in release notes.
6. **Tests.** Every release that touches persistence runs, on the emulator harness:
   - `MigrationTestHelper` from the oldest supported upstream version to the current one
     (at least 25 → current), with synthetic rows in every affected table;
   - for enum additions: a database at the current version containing the new values, read
     back through the DAO.
   JVM unit tests cover state logic with fakes; they do not replace migration tests.

### Upstream synchronisation

| Step | Rule |
|---|---|
| Cadence | On every upstream release tag, or at least monthly |
| Branch | `upstream-sync/<yyyy-mm-dd>` from fork `master`; `git merge upstream/<tag or master>` (**merge, never rebase**) |
| Conflict hot spots | `MessagesService.kt`, `MessageStateTransitions.kt`, `ProcessingState.kt`, `AndroidManifest.xml`, `app/build.gradle`, `.github/workflows/*` (guards), `WebService.kt` |
| After merge | Check every modified upstream file still carries its Apache §4(b) notice; new upstream workflows get the repository guard; schema version still equals upstream's |
| Verification | `Fork CI` green on the merge commit; emulator run if upstream changed persistence; dependency scan diff attached |
| PR | Lists the upstream range (`old..new` SHAs), conflicts resolved and why, and any upstream fix that replaces a fork patch (then the fork patch is dropped) |
| Record | Upstream base SHA recorded in the PR and in release notes |

## Consequences

- No version collisions; upstream migrations apply unchanged.
- Fork-only data lives apart and is easy to drop if upstream adopts the feature.
- Cost: a second database file whenever the fork needs its own tables, plus code-level
  consistency handling between the two.
