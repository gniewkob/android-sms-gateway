# Private endpoint policy — integration boundary

This increment introduces a pure, fork-only validator and regression fixtures.
It is intentionally not called from runtime paths yet, so the existing profile
and PR #10 build evidence remain unchanged.

For the first MyDevil deployment the approved endpoint is a dedicated HTTPS
DNS hostname on port 443 with the standard /api/mobile/v1 path. No configured
hostname is selected in this PR. The trusted approved hostname must be supplied
independently of imported/remote settings and the same approval must cover
REST and SSE. Invalid or absent settings must leave the appliance offline.
The validator performs no DNS or I/O.

Before enabling the appliance profile:
- enforce the policy at configuration import and at each client construction,
  with consistent REST/SSE behavior and cache invalidation when settings change;
- prevent redirects to unapproved endpoints and use normal system TLS trust;
- disable the local HTTP service and public-cloud fallback in appliance builds;
- verify both builds, actual merged manifests, and emulator network behavior
  with synthetic fixtures only.

This PR does not implement these runtime restrictions or authorize deployment.
