# TLS Test

A minimal Android app (Android 10 / API 29 through Android 14 / API 34) that checks
whether the **platform TLS stack and system trust store** can connect to a list
of endpoints.

Each endpoint is fetched with `HttpsURLConnection` using the default socket
factory, trust manager and hostname verifier, which is the same code path an
ordinary app uses. The app has no third-party dependencies.

For each endpoint the report shows:

- OK/FAIL, the HTTP status, the negotiated TLS protocol and cipher suite
- the certificate chain the server sent, and whether each issuer is in the
  device's system CA store
- on failure, a failure type that separates network problems (DNS, TCP
  connect) from TLS problems (expired, untrusted chain, hostname mismatch,
  handshake negotiation), the full exception chain, plus a second diagnostic handshake
  (still validated by the system trust manager) to capture the chain the server
  presented

The report header records the device, Android version and security patch, the
TLS provider, the Conscrypt mainline module version, and the number of system
CAs. On Android 14 the Conscrypt module also carries the updatable CA store; on
Android 10-13 the CA store is part of the system image and changes only with
OS updates.

Results on older versions may legitimately differ: TLS 1.3 is available from
Android 10, but older devices that have not received OS updates have older
root stores, so the controls and targets may fail there for genuine reasons.

## Endpoints

Edit the list in the app (it is saved between runs), or change the defaults in
`app/src/main/res/values/strings.xml` (`default_endpoints`). Accepted forms:
`host`, `host:port`, `https://host[:port]/path`. Anything after `#` is a comment.

The shipped defaults are the 14 eMudhra test endpoints on
`we-have-a-problem.com`, followed by controls: `www.google.com` (should
succeed) and three badssl.com hosts that should fail (expired certificate,
wrong hostname, untrusted root).

## Building

Requires JDK 17 and the Android SDK (platform `android-36`, build-tools).
Point to the SDK in `local.properties` (`sdk.dir=...`) or with `ANDROID_HOME`.

    ./gradlew assembleRelease

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Release
builds are signed with the debug key so they can be sideloaded directly:

    adb install -r app/build/outputs/apk/release/app-release.apk

Use **Share** to send the report from the device.
