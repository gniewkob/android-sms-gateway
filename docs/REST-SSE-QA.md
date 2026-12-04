# REST/SSE contract fixtures — JVM only

## Scope

The test-only loopback fixture uses the existing OkHttp and OkHttp SSE
dependencies, the application Gson configuration, and GatewayApi DTOs.
The server fixture uses Apache-2.0 licensed MockWebServer, pinned to the
existing OkHttp version (4.10.0) in testImplementation only. The previous
JDK HttpServer fixture failed on the Android Kotlin unit-test classpath.
The test dependency does not belong in debugRuntimeClasspath.
It has no registration, send, inbox upload, state mutation or event-routing
implementation. It accepts only the two GET paths used by the fixtures.
The test client disables proxies, redirects and automatic connection retries;
an interceptor restricts requests to the fixture's IPv4 loopback address,
ephemeral port, and two paths. The actual appliance transport policy is not
relaxed. No runtime source, manifest, runtime dependency or database changes.

## Source basis

- Android GatewayApi.kt and ExternalEventType.kt at master base
  fb1fb644c3ebc156c68f0432927dcd368f497ea0: mobile message GET path,
  bearer header, fifo query, list DTO, SettingsUpdated event type.
- Pinned server source
  [README](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/README.md)
  establishes the mobile API prefix.
- Pinned server [SSE service](https://github.com/android-sms-gateway/server/blob/f07dbc74c353e87a7781203d8af74918aa6784c8/internal/sms-gateway/modules/sse/service.go)
  establishes the text/event-stream media type, event/data fields,
  JSON payload serialization, blank-line delimiter and :keepalive comment.
  The fixture's empty event payload and HTTP status cases are synthetic,
  not a captured production response or exhaustive mobile API specification.

## Acceptance

Run on the local workstation with JDK 17 using both existing build profiles.
The eight JUnit cases verify an empty queue decoded by the application Gson,
fixture authentication rejection, visible HTTP 503, disabled redirect,
SSE event parsing and keepalive handling, explicit re-open after EOF,
401 handling, and wrong-media-type rejection. All sockets and asynchronous
clients are closed by fixture teardown. The callback wait is bounded.

Fixture authentication is not actual server authentication. The test-specific
OkHttp client does not instantiate GatewayApi or SSEManager, and the explicit
re-open test does not validate automatic reconnect or event coalescing.
This is contract-fixture QA, not backend/Android end-to-end acceptance.
The next integration gate needs separately approved isolated QA, no actual
messages or credentials in test evidence, fake transport only, and real
client/server authentication, TLS, SSE lifecycle and reconciliation evidence.
Do not connect this fixture to MyDevil, upstream, or a physical device.
