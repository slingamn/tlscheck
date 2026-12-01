# TLS Test UI redesign

## Context
The app works on a real Android 13 tablet. Today it is one screen
(`MainActivity.java`, `res/layout/activity_main.xml`): a free-text endpoint box
with `#` comments, Run/Reset/Share buttons, and one long monospace report
headed by the system info dump. The user wants structured endpoint entries
(address + expected outcome), per-entry status icons updated by "Run all",
and the system info on its own screen. Plain Android views, no new libraries
(APK stays small, builds offline from the existing Gradle cache).

## Screens

### Main screen (`MainActivity`)
```
+--------------------------------+
| TLS Test        [> Run] (i) :  |   action bar: Run all, System info, ⋮
|--------------------------------|   ⋮ = Share report, Reset to defaults
| 4 passed  1 failed  13 not run |   summary line
| [v] dv-g3b-emudhra...          |   row: status icon, address,
|     rejected: untrusted chain  |        second line = outcome detail
| [!] ov-g3b-emudhra...          |
|     CONNECTED (TLSv1.3)        |
|                           (+)  |   floating add button
+--------------------------------+
```
- `ListView` + `BaseAdapter` (framework; RecyclerView would need AndroidX).
- Tap row -> details screen. Long-press -> menu: Edit / Delete (delete asks
  to confirm).
- (+) -> add dialog. Add/edit dialog: address field + radio group
  "Expect: connect / reject"; validated with `TlsProbe.parseEndpoint`
  (error shown inline, dialog stays open). Editing an entry resets its status.
- Run all: runs entries in order on a background thread; each row shows a
  spinner while running, then its final icon. Run, add, edit, delete and
  reset are disabled while a run is in progress.
- The action bar comes from the existing `Theme.DeviceDefault.DayNight`
  (already has one); actions via `onCreateOptionsMenu` with `showAsAction`.
- The (+) button: `ImageButton` with an oval background drawable and
  elevation, bottom-right in a `FrameLayout` over the list.

### Details screen (`ResultActivity`, opened with the entry id)
- Header: big status icon, address, expectation, plain-language verdict
  (e.g. "FAIL: connected, but this endpoint should have been rejected").
- Below: that endpoint's monospace report (failure type, error chain,
  TLS version/cipher, certificate chain, "issuer in system CA store").
- "Not run yet" message if there is no result.

### System info screen (`SystemInfoActivity`, from (i))
- Monospace scrolling text of `TlsProbe.environmentReport(...)` (device,
  Android version, patch, build, TLS provider, Conscrypt module, CA counts).
- Back (action bar Up and system Back) returns to main.

## Status states (icon shape + colour)
| Status | Icon (vector drawable) | Meaning |
|---|---|---|
| NOT_RUN | grey dash | not tested since app start/edit |
| RUNNING | small ProgressBar spinner | in progress |
| NETWORK | grey cloud-off | DNS failed, TCP refused/unreachable, any timeout, or connection dropped before TLS finished; never a pass |
| PASS_CONNECTED | green check | handshake OK, expected connect |
| PASS_REJECTED | green shield | TLS rejection, expected reject |
| FAIL_REJECTED | red cross | TLS rejection, expected connect |
| FAIL_CONNECTED | orange-red warning triangle | handshake OK, expected reject (alarm) |

Each icon has a content description for accessibility. Icons are hand-written
vector drawables (Material Symbols shapes, Apache 2.0) in `res/drawable/`.

## The test itself: handshake only, no HTTP
Per endpoint, using only system defaults:
1. TCP connect (`Socket.connect`, 15 s timeout).
2. Layer TLS with `HttpsURLConnection.getDefaultSSLSocketFactory()
   .createSocket(raw, host, port, true)` (system Conscrypt, system trust
   store and network security config; host passed for SNI and for the
   hostname-aware trust check), then `startHandshake()`.
3. Hostname check with `HttpsURLConnection.getDefaultHostnameVerifier()
   .verify(host, session)`, the same verifier apps use; a mismatch counts as
   a TLS rejection.
4. Record protocol, cipher suite and the peer certificate chain; close.
No HTTP request is sent; URL paths in addresses are accepted but ignored.

## Outcome logic (pure Java, JVM-testable)
- "Connected" = handshake completed and hostname verified.
- "Rejected" = TLS-category failure: untrusted chain, expired/not-yet-valid,
  hostname mismatch, handshake failure/alert.
- NETWORK = DNS failure, TCP refused/unreachable, any timeout, or any other
  error before the handshake completed.
- New `Outcome.evaluate(boolean expectConnect, Category category)` (category
  CONNECTED / TLS / NETWORK) returns the Status.

## Code changes
- `FailureClassifier.java`: add `enum Category { NETWORK, TLS, OTHER }` on
  `Failure`, replacing the `reachedTls` boolean; timeouts become NETWORK.
- `TlsProbe.java`: replace the `HttpsURLConnection` fetch with the
  handshake-only test above; drop `RecordingSocketFactory` (no longer
  needed). `Result` gains `category` and `summary` (row second line, e.g.
  "rejected: untrusted chain", "connected: TLSv1.3",
  "network: DNS lookup failed"). Keep the diagnostic handshake
  (`RecordingTrustManager`) for TLS failures, to show the chain the server
  sent. `environmentReport` unchanged.
- `FailureClassifier.java`: hostname mismatch is now detected directly by
  the verifier returning false (no exception), reported as a TLS failure.
- New `Endpoint.java`: `id` (UUID string), `address`, `expectConnect`;
  JSON (de)serialisation with the built-in `org.json`.
- New `EndpointStore.java`: load/save list as JSON in SharedPreferences (new
  key; old free-text pref ignored, so first launch shows the new defaults);
  defaults from `res/raw/default_endpoints.json`.
- New `Status.java` + `Outcome.java` (enum and mapping above).
- New `TestRunner.java`: process-wide singleton holding per-entry
  status/results, the single-thread executor, and listeners; activities
  register in `onStart`/unregister in `onStop`, so a run survives rotation and
  the details screen can read results by entry id. Results live in memory
  only.
- `MainActivity.java`: rewritten for the list, menu, dialogs and share.
  Share text = environment report + each entry's "Expected/Status" line and
  report + summary (same shape as today's report).
- New `ResultActivity.java`, `SystemInfoActivity.java`, and layouts
  `activity_main.xml` (rewritten), `item_endpoint.xml`, `dialog_endpoint.xml`,
  `activity_result.xml`, `activity_system_info.xml`; `res/menu/main.xml`;
  new strings; manifest entries for the two activities (parent = main).
- Defaults (`res/raw/default_endpoints.json`): 14 eMudhra URLs expect
  reject; `www.google.com` expect connect; expired / wrong.host /
  untrusted-root `.badssl.com` expect reject. Remove `default_endpoints`
  string.
- `README.md`: describe new UI, entry fields, status meanings, and that the
  test is handshake + hostname check only (no HTTP).

## Verification
1. `./gradlew --offline assembleDebug assembleRelease lintDebug`: builds,
   lint shows only the known `OldTargetApi`.
2. JVM harness in the scratchpad (as before) for `FailureClassifier` +
   `Outcome.evaluate`: every reachable status for both expectations,
   timeout -> NETWORK, network failure on an expect-reject entry -> NETWORK
   (not a pass).
3. JVM harness for `Endpoint` JSON round-trip (org.json is in android.jar
   only as stubs, so test that on-device instead if the stubs throw).
4. User sideloads on the Android 13 tablet and checks: defaults appear;
   Run all shows spinners then icons; badssl.com controls green (shield),
   google green (check); eMudhra rows show their real verdict; add/edit/
   delete/reset; tap -> details; (i) -> system info; Share includes system
   info; rotate during a run keeps progress.
5. Commit to master after the user confirms.

## Implementation notes (deviations from the plan above)
- The judgement lives in `Status.evaluate(expectConnect, Category)` rather
  than a separate `Outcome` class; `Category` (CONNECTED / REJECTED / NETWORK)
  is its own enum.
- Address parsing moved out of `TlsProbe` into a plain-Java `Address` class,
  so it can be checked on the JVM along with `Status` and
  `FailureClassifier`.
- New entries default to "expect connect" in the add dialog.
