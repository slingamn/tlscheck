# TLS Check

A minimal Android app (Android 7.0 / API 24 through Android 14 / API 34) that checks
whether the **platform TLS stack and system trust store** can connect to a list
of endpoints.

Each endpoint is tested with a TLS handshake only, using the system defaults
that any app gets: TCP connect, then the default `SSLSocketFactory` (system
Conscrypt, system trust store, network security config), then the default
hostname verifier. No HTTP request is sent. The only library is AndroidX
RecyclerView, which draws the endpoint list; it plays no part in the TLS
test.

## Using the app

- The main screen lists the endpoints. Each has an **address** (`host`,
  `host:port` or an `https://` URL; any path is ignored) and an **expected
  result**: the connection should either succeed or be rejected.
- Each endpoint can also have a **minimum TLS version** (TLS 1.2 or TLS 1.3;
  the default is no required minimum). The handshake is unchanged;
  afterwards, a connection that negotiated an older version doesn't meet the
  requirement ("Connected — TLSv1.2 (below required TLS 1.3)"). That fails
  an endpoint expected to connect, and passes one expected to be rejected,
  e.g. a server that only supports TLS 1.2 when you require 1.3.
- **+** adds an endpoint, on a full-screen editor with **Save** in the top
  bar.
- **Drag the ≡ handle** at the end of a row to reorder the list. TalkBack
  users get "Move up" / "Move down" actions instead.
- **Run all** (▶ in the top bar) tests every endpoint in order; each row's
  icon updates as it finishes. While a run is in progress the button becomes
  **Stop** (■): the test in progress is cut off and its row goes back to
  "Not run", and finished results are kept.
- **Tap** an endpoint for its full result: verdict, failure type, error
  chain, TLS version and cipher, and the certificate chain the server sent.
  For each certificate: subject, issuer, validity, what issued it, the serial
  number, the SHA-256 fingerprint,
  and the SHA-256 of its public key (SPKI), the kind of hash Android's
  certificate blocklist uses. All in plain hex, ready to paste into tools such
  as crt.sh.
- "Issued by" says where each certificate's issuer was found, checked by
  signature, not just by name: another certificate in the chain, a system CA,
  itself (self-signed), or nowhere known. It also flags a certificate whose
  issuer name matches a system CA whose key didn't sign it. This is the app's
  own analysis, for information: Android's verdict is the result and reason
  above. For example, a blocklisted intermediate can still show a verified
  system CA as its issuer. Its top bar
  has **Run again** (retest just this endpoint), **Edit**, and **Delete**
  (trash icon).
- **System info** (ⓘ) opens the System info screen: device, Android version and security
  patch, build, TLS provider, Conscrypt module version, Google Play system
  update version, CA store counts, and the TLS versions and cipher suites
  this device offers (in preference order).
- Each endpoint's result also shows the IP address it connected to (IPv4 or
  IPv6) and how long each phase took: DNS, TCP connect, and the TLS
  handshake. A rejected endpoint's diagnostic retry connects to the same
  address.
- **⋮ → View report** shows the full text report: system info, every
  endpoint's result, and a summary. It has Share and Save buttons that send
  exactly what's on screen. **⋮ → Share report** sends the same text
  directly. These are available whenever no run is in progress, even before
  any test has run (system info is useful on its own; untested endpoints are
  listed as not run). **⋮ → Save report** writes the same text to
  `Documents/TLS Check/tls-check-<device model>-<date>-<time>.txt`, visible
  in the Files app. On Android 7-9 it opens the system "Save as" picker
  instead, with the same file name suggested, so that the app needs no
  storage permission. **⋮ → Reset to defaults** restores the default list.

### Status icons

| Icon | Meaning |
|---|---|
| grey dash | not run yet (a spinner while running) |
| grey cloud with a slash | network problem: DNS failure, connection refused or unreachable, timeout, or another error before TLS completed. Never counts as a pass. |
| grey warning triangle | no result because the app hit an internal error while testing this endpoint (details on the endpoint's screen). Never counts as a pass. |
| green check | **pass**: connected, as expected |
| green shield | **pass**: rejected, as expected; or connected with a TLS version below the endpoint's minimum, when rejection was expected |
| red ✕ | **fail**: rejected, but should have connected; or connected with a TLS version below the endpoint's minimum |
| red warning triangle | **fail**: connected, but should have been rejected |

"Connected" means the TLS handshake completed and the hostname check passed.
"Rejected" means a TLS-level refusal: untrusted chain, expired or not-yet-valid
certificate, hostname mismatch, or a handshake failure.

Each row's second line says what happened and why, e.g. "Rejected — untrusted
root" or "Connected — TLSv1.3". The expectation is added only when the result
didn't match it ("Connected — TLSv1.3 (expected rejection)") or the endpoint
hasn't been tested yet ("Not run — expects rejection"). So an expected
rejection that happened for an unrelated reason is easy to spot.

### Where the short reasons come from

The reason is taken from the first of these that gives one, and the details
screen says which was used:

1. Android's structured reason code on a certificate-path failure (e.g.
   "untrusted root", "certificate revoked").
2. A table of known Android / BoringSSL error messages (e.g. "distrusted
   certificate (blocklist)", "no common TLS version"). This wording comes from
   the TLS stack's implementation and can change between Android versions.
3. The type of the error (e.g. "untrusted chain", "hostname mismatch").

The reason never changes whether a result counts as connected, rejected or a
network problem; that is decided by the error type alone. The full error is
always on the details screen.

### System info notes

On Android 14 the Conscrypt module also carries the updatable CA store; on
Android 10-13 the CA store is part of the system image and changes only with
OS updates. Results on older versions may legitimately differ: devices that
have not received OS updates have older root stores.

On Android 7-9, Conscrypt is part of the system image, not an updatable
module, so the Conscrypt module and Google Play system update lines say
"none". Expect differences there that are real, not app bugs:

- No TLS 1.3 (added in Android 10), so an endpoint that requires TLS 1.3
  fails, e.g. `www.google.com` in the default list.
- Certificate blocklist and root store as of the device's last OS update.
  For example, Android 7.0 lacks the Let's Encrypt root (added in 7.1.1).
  The eMudhra endpoints may connect, or be rejected for another reason such
  as an untrusted root; the row text says which.

Android 7.0 is the oldest version supported because it is the first where
apps don't trust user-installed CAs by default, so results are comparable
across all supported versions. On Android 7-9 the app uses a light theme
(dark mode arrived in Android 10).

## Endpoints

The endpoint list is saved on the device. The defaults are in
`app/src/main/res/raw/default_endpoints.json`, in this order:

- `www.google.com`: expected to connect, with a minimum of TLS 1.3.
- The 14 eMudhra test endpoints on `we-have-a-problem.com`: expected to be
  rejected (they serve certificates signed by a compromised intermediate).
- Three badssl.com hosts, expected to be rejected: expired certificate,
  wrong hostname, untrusted root.
- `tls-v1-2.badssl.com:1012`, which only supports TLS 1.2: expected to be
  rejected, with a minimum of TLS 1.3.

The defaults are only loaded on first launch and by ⋮ → Reset to defaults.

## Building

Requires JDK 17 and the Android SDK (platform `android-36`, build-tools).
Point to the SDK in `local.properties` (`sdk.dir=...`) or with `ANDROID_HOME`.

    ./gradlew assembleRelease

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Release
builds are signed with the debug key so they can be sideloaded directly:

    adb install -r app/build/outputs/apk/release/app-release.apk

Use **⋮ → Share report** or **⋮ → Save report** to get the results off the
device.

## Versions

The version is set in `app/build.gradle.kts`: `versionName` is the version
users see (e.g. `0.0.1`), and `versionCode` goes up by one with every release.
Both are plain literals, because F-Droid reads them as text. Each release
commit is tagged `v<versionName>` with an annotated tag, e.g. `v0.0.1`.

## License

0BSD; see `LICENSE`. The icon shapes in `app/src/main/res/drawable/` that
say so come from Material Icons (Apache License 2.0).
