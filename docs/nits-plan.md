# TLS Check: nits after second device test

## Context
The per-endpoint actions, full-screen editor and drag-to-reorder (commit
08e34dc on master) were tested on the user's Android 13 tablet: "It looks
very good". The user has a few small nits. The previous plans are recorded in
`docs/ui-redesign-plan.md` and `docs/device-test-fixes-plan.md`.

## Nits

### 1. Clunky row text ("expect reject · rejected: certificate rejected")
- **Row second line** (`MainActivity.RowHolder.bind`): show the outcome and
  reason only. Mention the expectation only when it matters (decided by the
  user):
  - Pass: "Rejected — untrusted chain", "Connected — TLSv1.3"
  - Fail: "Connected — TLSv1.3 (expected rejection)",
    "Rejected — untrusted chain (expected to connect)"
  - Network: "No result — DNS lookup failed"
  - Not run: "Not run — expects rejection" / "Not run — expects to connect";
    running: "Testing…"
- `TlsProbe.Result.summary` becomes the bare outcome + reason
  ("Rejected — untrusted chain"). Drop the "rejected: " / "network: " /
  "connected: " prefixes (`TlsProbe.java`, `TestRunner.runEndpoint`).
  `Endpoint.expectationLabel()` is removed or reworded.
- **Short reasons:** `FailureClassifier` (plain Java) tries three layers in
  order, and takes the first that gives a reason. **Only the label changes:**
  the category (CONNECTED / REJECTED / NETWORK) is still decided by exception
  type exactly as now, and network causes are still checked first.
  1. **Structured reason codes:** `CertPathValidatorException.getReason()`
     anywhere in the cause chain.
     - `BasicReason`: EXPIRED -> "certificate expired"; NOT_YET_VALID ->
       "certificate not yet valid"; REVOKED -> "certificate revoked";
       UNDETERMINED_REVOCATION_STATUS -> "revocation status unknown";
       INVALID_SIGNATURE -> "invalid signature"; ALGORITHM_CONSTRAINED ->
       "weak algorithm".
     - `PKIXReason`: NO_TRUST_ANCHOR -> "untrusted root"; NAME_CHAINING ->
       "broken chain"; NOT_CA_CERT -> "issuer is not a CA";
       INVALID_KEY_USAGE -> "invalid key usage"; PATH_TOO_LONG ->
       "chain too long"; INVALID_NAME -> "name constraint violated";
       INVALID_POLICY -> "policy check failed"; UNRECOGNIZED_CRIT_EXT ->
       "unrecognized critical extension".
     - UNSPECIFIED -> fall through to layer 2. When `getIndex() >= 0`, the
       details screen adds "at certificate N of the validated path".
  2. **Known message fragments** (case-insensitive, any exception in the
     chain), as a small ordered table:
     - "blocklisted" / "blacklisted" -> "distrusted certificate (blocklist)"
     - "transparency" -> "certificate transparency check failed"
     - "Trust anchor for certification path not found" -> "untrusted root"
     - "Pin verification failed" -> "certificate pin mismatch"
     - "TLSV1_ALERT_PROTOCOL_VERSION", "UNSUPPORTED_PROTOCOL" ->
       "no common TLS version"
     - "NO_SHARED_CIPHER", "NO_CIPHERS_AVAILABLE" -> "no common cipher suite"
     - "SSLV3_ALERT_HANDSHAKE_FAILURE" -> "server refused handshake"
     - "TLSV1_UNRECOGNIZED_NAME" -> "server doesn't recognize the host name"
     - "WRONG_VERSION_NUMBER" -> "not a TLS server on this port"
     - "Connection reset" -> "connection reset during handshake"
  3. **Exception type** (today's labels, with the bare-`CertificateException`
     fallback reworded "certificate rejected (no reason given)").
- Each `Failure` also records **which layer produced the reason**, and the
  details screen and report show it, e.g. "Reason: untrusted root (from
  Android's error message)". The raw error chain stays on the details screen
  as now.
- The message table is built from known Android/Conscrypt/BoringSSL wording,
  not from a real device report (the user can't provide one now). Refine it
  later from a Share report, especially for the eMudhra rows.
- **Check:** extend the scratchpad JVM harness with exceptions carrying each
  reason code and each message fragment. Check the layer order (a reason code
  beats a message, a message beats the type), that unknown messages fall back
  to the type label, and that categories are unchanged from today for every
  existing harness case.

### 2. Save the report as a text file
- **Menu:** ⋮ gets "Save report" below "Share report" (`res/menu/main.xml`,
  `showAsAction="never"`). It's enabled under the same conditions as Share
  (not running, and there are results).
- **Content:** the same text as Share (`TestRunner.shareReport()`).
- **Where:** `Documents/TLS Check/` in shared storage, via `MediaStore` (API
  29+; needs no storage permission, and the user can see the file in the
  Files app):
  - Insert into `MediaStore.Files.getContentUri(VOLUME_EXTERNAL_PRIMARY)`
    with `DISPLAY_NAME`, `MIME_TYPE` "text/plain",
    `RELATIVE_PATH` = `Environment.DIRECTORY_DOCUMENTS + "/TLS Check"`, and
    `IS_PENDING` 1.
  - Write UTF-8 through `ContentResolver.openOutputStream`, then set
    `IS_PENDING` 0. If writing fails, delete the pending entry.
- **Name:** `tls-check-<model>-<yyyyMMdd-HHmmss>.txt`, using `Build.MODEL`
  with anything other than letters, digits and `-` replaced by `-`. This
  makes it easy to tell files apart when collecting reports from several
  devices. Read back the real `DISPLAY_NAME` after inserting, because
  MediaStore renames duplicates.
- **Feedback:** a long toast, "Saved to Documents/TLS Check/<name>" (see
  nit 6). On failure, a toast with the error message, and nothing is left
  half-written.
- **Code:** a new `ReportSaver` class (`save(Context, String text)` returns the
  saved name or throws). It runs on a background thread from `MainActivity`,
  and the toast is posted to the UI thread.
- Strings: `action_save_report`, `report_saved` ("Saved to Documents/TLS
  Check/%1$s"), `report_save_failed` ("Couldn't save the report: %1$s").
- README: mention ⋮ → Save report and where files go.

### 3. Delete as a visible trash icon on the details screen
- `res/menu/result.xml`: the Delete item gets a new trash icon
  (`res/drawable/ic_action_delete.xml`, Material "delete" shape, tinted
  like the other action icons) and `showAsAction="ifRoom|withText"`, after
  Run again and Edit.
- The confirmation dialog and the return to the list after deleting stay as
  they are. It's disabled during a run, like the other actions; the existing
  `onPrepareOptionsMenu` loop already dims icons.
- On narrow phones Android may move it back into ⋮; on the tablet it always
  shows.
- README: Delete is in the details screen's top bar, not under ⋮.

### 4. Red, not orange, for "connected, but should have been rejected"
- `res/drawable/ic_status_fail_connected.xml`: change the fill from
  `@color/status_alarm` to `@color/status_fail`. Keep the warning-triangle
  shape, so the two failure states still differ by shape (✕ vs ⚠).
- Remove the now-unused `status_alarm` from `res/values/colors.xml` and
  `res/values-night/colors.xml`.
- README status table: "red warning triangle".

### 5. Run all becomes Stop while tests are running
- **Menu** (`MainActivity.onPrepareOptionsMenu`): while `runner.isRunning()`,
  the `action_run` item shows title "Stop" and a new stop icon
  (`res/drawable/ic_action_stop.xml`, Material "stop" square, tinted like
  the others), and stays enabled. Otherwise it shows "Run all" / ▶ as now.
  Tapping it while running calls `runner.stop()`. Once Stop has been tapped,
  the item is disabled until the run has wound down (a fraction of a
  second).
- **`TestRunner.stop()`:** sets a `stopRequested` flag (main thread and
  worker; `volatile`) and calls `probe.cancel()` on the probe in use. The
  worker loop in `runAll` checks the flag before each endpoint and stops.
  - For the endpoint that was in progress, the result is discarded and its
    status reset to NOT_RUN, not recorded as a network failure caused by the
    stop.
  - Finished results are kept; the remaining endpoints stay NOT_RUN.
  - `finishRun()` clears `running` and `stopRequested` as now, then notifies.
  - Also covers `runOne` (from the details screen), which has no Stop button
    of its own.
- **`TlsProbe.cancel()`:** the probe keeps its current raw `Socket` in a
  `volatile` field; `cancel()` closes it, so a blocked connect or handshake
  throws at once instead of waiting out the 15 s timeout. The thrown
  exception is ignored, because `stopRequested` is checked before posting
  the result.
- New string `action_stop` ("Stop"). The summary line during a run is
  unchanged.
- README: mention Stop.

### 6. Rename the app "TLS Check"
With a space, the normal style for Android app labels.
- User-visible text:
  - `app_name` in `res/values/strings.xml` (launcher label, main title)
  - the report header and Share subject ("TLS Check report", in
    `TestRunner.shareReport()` and `MainActivity.share()`)
  - the README title and text
- Save report (nit 2) uses `Documents/TLS Check/` and
  `tls-check-<model>-<timestamp>.txt`.
- `settings.gradle.kts` `rootProject.name` = "TLS Check".
- `CLAUDE.md`: mention the display name.
- **Package renamed too** (user's decision; only installed on their own
  devices): `network.stronghold.tlstest` -> `network.stronghold.tlscheck`.
  - `app/build.gradle.kts`: `namespace` and `applicationId`.
  - `git mv` the sources from `app/src/main/java/network/stronghold/tlstest/`
    to `.../tlscheck/`, and update the `package` lines. The manifest uses
    relative names (`.MainActivity`), so it needs no change.
  - It installs as a new app: the user uninstalls the old "TLS Test" first,
    and the new app starts with the default endpoint list.
  - `CLAUDE.md`: the package line and the code-map path.
- **Unchanged:** Java class names and the repo directory. The older docs in
  `docs/` stay as historical records.
- Search the repo for remaining "TLS Test" / "TLSTest" / "tls-test" /
  "tlstest" strings and update them (except in historical `docs/`).
- Do the package rename first, as its own step, so the other nits' new files
  go straight into the new package directory.

## Order of work
All offline; no new dependencies.
1. Nit 6's package rename (`git mv`, `package` lines, build file), then
   build.
2. Nits 4, 3, 6 (rest of rename): resources and strings only.
3. Nit 1: `FailureClassifier` layers + JVM harness, then row text.
4. Nit 5: Stop.
5. Nit 2: Save report.
6. README, `CLAUDE.md`, and a copy of this plan in
   `docs/nits-plan.md` with implementation notes.

## Verification
- `./gradlew --offline --no-daemon assembleRelease lintDebug`; lint shows only
  `OldTargetApi` (plus "newer Gradle available").
- User sideloads `app/build/outputs/apk/release/app-release.apk` and checks
  each nit:
  - Rows read "Rejected — …" / "Connected — …"; the expectation appears only
    on a mismatch or on untested rows.
  - Details screens show the reason's source.
  - ⋮ → Save report shows the toast; the file is in Files ->
    Documents/TLS Check and matches what Share sends. Saving twice gives two
    files.
  - The details screen's top bar shows Run again, Edit and a trash-icon
    Delete. Delete still confirms, and all three are dimmed during a run.
  - An expect-reject entry that connects shows a red ⚠ (to test: edit
    www.google.com to expect rejection and run it).
  - During Run all the button reads ■ Stop. Tapping it stops within about a
    second: the row in progress goes back to Not run, finished rows keep
    their results, and the button returns to ▶ Run all. A new Run all works
    right after a stop.
  - After uninstalling the old "TLS Test", the new app installs as
    "TLS Check" with the default endpoints. The report header and saved file
    name use the new name. `aapt2 dump badging` shows the package
    `network.stronghold.tlscheck`.
  - To check that Stop cuts off a slow test: add an endpoint that times out
    (e.g. `10.255.255.1`, a non-routable address) and stop while it's
    running.
- Commit to master only when the user asks.

## Implementation notes (deviations from the plan above)
- The SharedPreferences file is also renamed (`tlstest` -> `tlscheck`). The
  renamed package installs as a new app anyway, so no data is lost by this.
- The details screen shows the reason and its source as a line in the
  report text ("Reason: untrusted root (from Android's reason code)"), not as
  a separate UI element.
- A pre-TLS `SocketException` whose message contains "Connection reset" is
  labelled "connection reset" (category NETWORK, source: message).
- `TlsProbe.cancel()` was checked on the JVM against a local server that
  accepts connections but never answers: the probe returned 1.0 s after
  cancel() instead of after the 15 s timeout. On the JVM the abort surfaces as
  "Rejected — handshake failed", which is why `TestRunner` discards the
  in-progress result after a stop.
- The cancelled probe also refuses new connections, so the diagnostic retry
  can't start after a stop.
