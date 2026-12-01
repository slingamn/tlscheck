# CLAUDE.md

Notes for Claude Code working in this repo. User-facing documentation is in
`README.md`. Plans and their implementation notes, oldest first:
`docs/ui-redesign-plan.md`, `docs/device-test-fixes-plan.md`,
`docs/nits-plan.md`.

## What this is

An Android app that tests whether the **platform** TLS stack (Conscrypt) and
**system** trust store accept a list of endpoints. The main question is
whether devices reject the eMudhra test endpoints, which serve certificates
signed by a compromised intermediate.

## Design decisions (keep unless the user says otherwise)

- **Plain Java and framework views, with one exception:
  `androidx.recyclerview:recyclerview`**, added deliberately for drag-to-reorder
  (`RecyclerView` + `ItemTouchHelper`) on the main list. No Compose, no Kotlin
  sources, no other libraries without asking. Otherwise use
  `android.app.AlertDialog`, the framework action bar, hand-written vector
  drawables.
  - The Gradle cache has everything for offline builds. A new dependency
    needs the user to turn the network on.
  - APK size: AGP 9 bundles the Kotlin stdlib even into this Java-only app
    (about 2 MB, so 2.2 MB before RecyclerView). RecyclerView brings AndroidX
    core, lifecycle and coroutines, for 5.7 MB in total. Minification (R8) is
    off; turning it on would shrink this a lot, but hasn't been tried.
- **minSdk 24 (Android 7.0), targetSdk 34 (Android 14).** API 24 is the
  first release where apps don't trust user CAs by default, so results are
  comparable across versions; don't go lower. API 29+ only, behind
  `SDK_INT` checks: the Conscrypt / Google Play system update module
  versions (`PackageManager.MATCH_APEX`; "none" before 29), MediaStore
  Save report (7-9 use the `ACTION_CREATE_DOCUMENT` picker instead: no new
  permissions, by the user's decision), and the DayNight theme
  (`values-v29/themes.xml`; 7-9 get `Theme.DeviceDefault.Light`). The
  adaptive icon is in `mipmap-anydpi-v26`; 7.x uses the webp mipmaps. No
  device or emulator below Android 13 has been tested so far. The
  `OldTargetApi` lint warning is expected.
- **The test is the TLS handshake plus the default hostname check only**:
  TCP connect, `HttpsURLConnection.getDefaultSSLSocketFactory()
  .createSocket(raw, host, port, true)`, `startHandshake()`, then
  `HttpsURLConnection.getDefaultHostnameVerifier()`. No HTTP request. Never
  replace the system trust manager or socket factory in the primary test;
  `RecordingTrustManager` (delegates every check) is only for the diagnostic
  retry that captures the server's chain.
- **Outcome model:** `Category` = CONNECTED / REJECTED (any TLS-level refusal,
  including hostname mismatch) / NETWORK (DNS, TCP, any timeout, other I/O
  before TLS completes) / ERROR (an unexpected `RuntimeException` in the
  app while testing that endpoint: recorded on its row, and the run carries
  on). `Status.evaluate(expectConnect, minTls, category,
  protocol)`; NETWORK is never a pass, even for expect-reject entries.
- **Minimum TLS version** (`TlsVersion`: none / TLS 1.2 / TLS 1.3) per
  endpoint, independent of the expectation (the user's call: "expected to
  fail because it only supports 1.2 but we require 1.3" must be
  expressible). It is checked against the negotiated protocol *after* the
  default handshake; the client is never restricted with
  `setEnabledProtocols`. A connection below the minimum doesn't meet the
  requirement: expect connect -> `FAIL_TLS_VERSION` (red ✕); expect reject ->
  `PASS_TLS_VERSION` (green shield, verdict says it was the version check,
  not the device refusing). TLS 1.0/1.1 aren't offered: they're deprecated
  (RFC 8996), and a 1.0 minimum would mean no minimum.
- **Default endpoints** (`app/src/main/res/raw/default_endpoints.json`), in
  order: `www.google.com` expects connect with minimum TLS 1.3 (first, by the
  user's request); the 14 eMudhra URLs on `we-have-a-problem.com` expect
  **reject**; `expired`, `wrong.host`, `untrusted-root` `.badssl.com` expect
  reject; `tls-v1-2.badssl.com:1012` (TLS 1.2 only) expects reject with
  minimum TLS 1.3.
- **Release builds are signed with the debug key** for sideloading. The user
  chose not to set up a release key for now.
- App name "TLS Check"; package / applicationId `network.stronghold.tlscheck`
  (renamed from "TLS Test" / `network.stronghold.tlstest` on 2026-12-01;
  older docs in `docs/` use the old name).

## Code map (`app/src/main/java/network/stronghold/tlscheck/`)

- Plain Java, no Android imports (JVM-testable): `Address` (parse
  host / host:port / https URL with `java.net.URI`; names with underscores
  or non-ASCII characters are refused, and that's intentional (the user's
  call, after a review flagged it): public CAs don't issue certificates for
  underscore names, and internationalised names can be entered in their
  `xn--` form), `Category`, `Status`, `TlsVersion`,
  `CertIds` (serial, SHA-256 and SPKI SHA-256 as uppercase hex, no
  separators; checked against `openssl` for RSA and EC certs), `IssuerCheck`
  ("issued by" for each chain certificate: matched by canonical
  `X500Principal` *and* verified by signature against chain certs, then
  system CAs; flags name matches whose key didn't sign; informational only,
  separate from Android's verdict), and `FailureClassifier`.
  - `FailureClassifier`: the category comes from exception types only
    (network causes first). The short reason comes from the first of three
    layers: `CertPathValidatorException` reason code, a table of known
    message fragments, then the exception type. It records which layer was
    used. The message table is from known Conscrypt/BoringSSL wording. The
    "blocklisted" entry is confirmed on a real device: on the user's Android
    13 tablet (2026-12-01) the eMudhra endpoints show "Rejected — distrusted
    certificate (blocklist)". The other entries haven't been seen on a device
    yet; refine them from real reports.
- `TlsProbe`: the handshake test, diagnostic retry, system info report.
  - DNS is resolved explicitly (`InetAddress.getByName`, first address, as
    before) so per-phase timing (`TlsProbe.Timing`) and the connected address
    can be reported. The diagnostic retry reuses that address. DNS isn't
    interruptible, so Stop during a slow lookup waits for it.
  - System info includes the client's enabled TLS versions and cipher suites
    (`clientTlsCapabilities()`, an unconnected socket from the default
    factory) and the module-metadata package version (the "Google Play system
    update"). The manifest's `<queries>` declares the Conscrypt and
    module-metadata packages, needed for package lookups since Android 11.
  - On the JVM, `HttpsURLConnection.getDefaultHostnameVerifier()` rejects
    every name (the JDK checks host names elsewhere), so JVM harnesses need
    their own verifier to reach the success path. Android's default verifier
    is real.
- `Endpoint` (id, address, expectConnect, minTls; JSON key `minTls`,
  optional, default none), `EndpointStore` (JSON in SharedPreferences key
  `endpoints_v2`).
- `TestRunner`: process-wide singleton with endpoints, statuses, results
  (memory only) and the background run; activities listen in onStart/onStop.
  `stop()` cancels the probe in progress (`TlsProbe.cancel()` closes its
  socket) and discards that result, because the abort itself looks like a
  failure. Run jobs end in `try/finally` that posts `finishRun()`, so a run
  always ends. That matters because an exception escaping an executor thread
  crashes the app on Android, rather than being swallowed.
- `MainActivity`: list (`RecyclerView`; drag via the ≡ handle only, saved
  on drop with `TestRunner.move`; Move up/down accessibility actions), menu
  (Run all / Stop, System info, View report, Share, Save report, Reset),
  + button.
- Reports: `TestRunner.buildReport(callback)` always produces one (if no run
  has happened, system info is gathered on demand). View, Share and Save are
  enabled whenever no run is in progress (the user's call: system info alone
  is worth reporting). `ReportActivity` shows it, with Share/Save of the shown
  text; `ReportActions` holds the shared share/save code.
- `ResultActivity`: one endpoint's result, plus its actions: Run again
  (`TestRunner.runOne`), Edit, Delete. There's no long-press on the list.
- `EditEndpointActivity`: full-screen add/edit form, with Save in the action
  bar and a discard prompt on Back.
- `EndpointDialogs` (shared `checkNotRunning`, `confirmDelete`),
  `SystemInfoActivity`, `StatusViews` (status -> icon), `ReportSaver`
  (MediaStore, `Documents/TLS Check/`; on 7-9, writes to the document the
  "Save as" picker returns, which `ReportActions` starts and the activities
  forward from `onActivityResult`).

## Building and checking

- `./gradlew --offline --no-daemon assembleDebug assembleRelease lintDebug`
  builds from the Gradle cache. Lint should report only `OldTargetApi` (plus
  "newer Gradle available" after any online build)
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
- Releases (aiming for F-Droid eventually): bump `versionCode` by one and
  set `versionName` in `app/build.gradle.kts` (plain literals) and commit.
  The user creates the release tag `v<versionName>` themselves, signed with
  their own key: don't create tags. 0.0.1 = versionCode 1 (commit 5651aa0).
  License: 0BSD.
- Testing is by sideloading `app/build/outputs/apk/release/app-release.apk`
  onto real devices, not emulators.
