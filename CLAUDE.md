# CLAUDE.md

Notes for Claude Code working in this repo. User-facing documentation is in
`README.md`; the UI redesign plan and its deviations are in
`docs/ui-redesign-plan.md`.

## What this is

An Android app that tests whether the **platform** TLS stack (Conscrypt) and
**system** trust store accept a list of endpoints. The main question is
whether devices reject the eMudhra test endpoints, which serve certificates
signed by a compromised intermediate.

## Design decisions (keep unless the user says otherwise)

- **Plain Java, framework views, no third-party dependencies** (no AndroidX,
  no Compose, no Kotlin). Keeps the APK small and the build working offline
  from the Gradle cache. Use `ListView`/`BaseAdapter`, `android.app.AlertDialog`,
  framework action bar, hand-written vector drawables.
- **minSdk 29 (Android 10), targetSdk 34 (Android 14).** API 29 is where
  Conscrypt became an updatable mainline module (its version is read via
  `PackageManager.MATCH_APEX`). The `OldTargetApi` lint warning is expected.
- **The test is the TLS handshake plus the default hostname check only**:
  TCP connect, `HttpsURLConnection.getDefaultSSLSocketFactory()
  .createSocket(raw, host, port, true)`, `startHandshake()`, then
  `HttpsURLConnection.getDefaultHostnameVerifier()`. No HTTP request. Never
  replace the system trust manager or socket factory in the primary test;
  `RecordingTrustManager` (delegates every check) is only for the diagnostic
  retry that captures the server's chain.
- **Outcome model:** `Category` = CONNECTED / REJECTED (any TLS-level refusal,
  including hostname mismatch) / NETWORK (DNS, TCP, any timeout, other I/O
  before TLS completes). `Status.evaluate(expectConnect, category)`; NETWORK is
  never a pass, even for expect-reject entries.
- **Default endpoints** (`app/src/main/res/raw/default_endpoints.json`): the 14
  eMudhra URLs on `we-have-a-problem.com` expect **reject**; `www.google.com`
  expects connect; `expired`, `wrong.host`, `untrusted-root` `.badssl.com`
  expect reject.
- **Release builds are signed with the debug key** for sideloading. The user
  chose not to set up a release key for now.
- Package / applicationId: `network.stronghold.tlstest`.

## Code map (`app/src/main/java/network/stronghold/tlstest/`)

- Plain Java, no Android imports (JVM-testable): `Address` (parse
  host / host:port / https URL), `Category`, `Status`, `FailureClassifier`
  (exception cause chain -> category + label; network causes checked first).
- `TlsProbe`: the handshake test, diagnostic retry, system info report.
- `Endpoint`, `EndpointStore` (JSON in SharedPreferences key `endpoints_v2`).
- `TestRunner`: process-wide singleton with endpoints, statuses, results
  (memory only) and the background run; activities listen in onStart/onStop.
- `MainActivity` (list, menu, dialogs, share), `ResultActivity`,
  `SystemInfoActivity`, `StatusViews` (status -> icon).

## Building and checking

- `./gradlew --offline --no-daemon assembleDebug assembleRelease lintDebug`
  builds from the Gradle cache. Lint should report only `OldTargetApi`
  (see `app/build/reports/lint-results-debug.txt`).
- Lint's `NewApi` check is the authority on API levels. A plain `javac`
  against `android.jar` does **not** catch Android-missing methods, because the
  JDK's own `java.*`/`javax.*` classes shadow android.jar's.
- There are no unit-test dependencies. To check the plain-Java classes,
  compile them plus a throwaway harness with `javac` and run on the JVM (keep
  the harness in the scratchpad, not the repo). Classes that use `R` can't be
  compiled this way.
- A JVM run of `TlsProbe.probe` uses the JDK's TLS stack and trust store, not
  Conscrypt, so it checks control flow only and can't answer Android trust
  questions. Real answers come from the user sideloading onto devices.

## Workflow

- Commit to `master` only when the user asks; the user tests on a real
  device first.
- Testing is by sideloading `app/build/outputs/apk/release/app-release.apk`
  onto real devices, not emulators.
