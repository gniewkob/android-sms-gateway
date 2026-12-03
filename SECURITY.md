# Security policy — gniewkob/android-sms-gateway (SMS Gateway Appliance fork)

This fork of `capcom6/android-sms-gateway` is under active development and is **not
production ready**. Do not use it to carry real traffic.

## Reporting a vulnerability

- Please **do not** open a public issue, pull request or discussion for a security problem.
- Use GitHub private vulnerability reporting for this repository:
  **Security → Report a vulnerability**. *(Pending: the repository owner enables it in
  repository settings; until then, contact the owner through their GitHub profile and ask
  for a private channel.)*
- If the problem also affects the upstream project, it will be reported to upstream through
  upstream's own private advisory channel by the repository owner (see below). You may also
  report it to upstream directly through
  <https://github.com/capcom6/android-sms-gateway/security/advisories/new>.

We aim to acknowledge reports within 7 days and agree a disclosure date with you.

## Coordinated disclosure with upstream

- Issues that exist in upstream code are disclosed to upstream **privately first**, by the
  repository owner only, through upstream's GitHub private advisory form.
- Default embargo: until upstream ships a fix or 90 days after the private report,
  whichever comes first, unless the reporter, upstream and the owner agree otherwise.
- Fixes in this fork for upstream-affecting issues are worded neutrally and, where
  possible, merged after upstream has been informed.

## Scope

In scope: the Android application in this repository, its build and CI configuration, and
the appliance documentation. Out of scope: the upstream cloud service (`*.sms-gate.app`),
third-party services, and physical-device attacks that require an unlocked device.

## Supported versions

None yet. No release of the appliance variant has been published.
