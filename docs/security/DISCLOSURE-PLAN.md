# Disclosure review and plan (proposal)

| | |
|---|---|
| Status | **Proposal for the repository owner's decision.** Nothing here has been executed. |
| Date | 2026-12-03 |
| Rule | This document adds **no** vulnerability details. It refers only to finding IDs already in `SECURITY-REVIEW.md`. |

## 1. Current exposure

- PR #1 (merged into `master` on 2026-12-03) published `docs/SECURITY-REVIEW.md` in this
  **public** fork. The file names affected files and lines and describes failure scenarios.
- Most findings also apply to **upstream** `capcom6/android-sms-gateway`, which has many
  users. Upstream has not been informed. Upstream has no `SECURITY.md`; its GitHub
  private advisory form is available.
- Published Git history must not be rewritten (owner instruction). Removing or redacting the
  file in a new commit reduces discoverability but **does not remove** it from history,
  existing clones or caches.
- GitHub does not let the owner change the visibility of a fork of a public repository, so
  "make the fork private" is not an option for this repository as it stands
  (GitHub Docs, "About permissions and visibility of forks": forks of public repositories
  are public and their visibility cannot be changed).

## 2. Sensitivity review of the published findings

Grouping by how much the published text helps an attacker against **upstream** users
(no new detail added here):

| Group | Finding IDs | Assessment |
|---|---|---|
| Higher sensitivity: describes a concrete abuse path in upstream code | SEC-01, SEC-04, SEC-06 | Coordinate with upstream promptly |
| Medium: known weakness class, configuration-dependent | SEC-02, SEC-03, SEC-05, SEC-07, SEC-08, SEC-09, CLD-03, PRIV-01, PRIV-02 | Include in the upstream report |
| Reliability or fork-specific, not a vulnerability | DEL-01…DEL-05, CLD-01, CLD-02, CLD-04, LIF-01, LIF-02, OBS-01, SEC-10…SEC-12, PRIV-03 | Can be handled as ordinary upstream issues or PRs (DEL-01 already has a public fix in the fork's plan) |

## 3. Options

| Option | What it means | Pros | Cons |
|---|---|---|---|
| O1. Leave as is, report upstream now | Keep the file; owner files one private upstream advisory listing the IDs in groups 1–2 | Fastest protection for upstream users; honest about what is already public | Detail stays easy to find in the fork |
| O2. **Report upstream now + reduce public detail (recommended)** | O1, plus a follow-up PR replacing `SECURITY-REVIEW.md` with a summary table (ID, class, status, no file/line, no scenario); full text kept in a private location | Lowers discoverability going forward; future work stays private | History still contains the original; one more PR |
| O3. Private security workspace | Create a separate **private** repository (or use draft GitHub security advisories on this fork) for detailed findings and security-fix design | Clean separation for future findings | Two places to maintain |

O2 and O3 can be combined: O2 now, O3 for anything found later.

## 4. Proposed steps (owner actions marked)

1. **Owner:** enable private vulnerability reporting on this fork (Settings → Code security).
2. **Owner:** file one private advisory with upstream through
   <https://github.com/capcom6/android-sms-gateway/security/advisories/new>, listing the
   group 1 and group 2 finding IDs with their descriptions copied from the private copy,
   state that the fork's review is already public since 2026-12-03, and propose a 90-day
   embargo for anything not yet public.
3. **Owner decision:** choose O1, O2 or O2+O3. If O2: an agent prepares the redaction PR
   (summary only) and moves the full text to the private location chosen by the owner.
4. **All contributors:** from now on, no new vulnerability details in this public repository
   (enforced in `AGENTS.md` §5); security-fix PRs use neutral wording.
5. Record the upstream advisory reference (not its content) in this document once filed.

## 5. Not done by agents

Agents do not file upstream advisories, publish upstream, change repository settings or
create repositories on the owner's behalf.
