package network.stronghold.tlscheck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.Provider;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * Tests whether a TLS handshake to an endpoint succeeds using only the
 * platform TLS stack (Conscrypt), the platform trust store and the default
 * hostname verifier, exactly as an ordinary app would.
 */
final class TlsProbe {
    private static final int TIMEOUT_MS = 15_000;

    /** The socket of the connection in progress, so cancel() can close it from another thread. */
    private volatile Socket current;
    private volatile boolean cancelled;

    /**
     * Aborts the connection in progress (a blocked connect or handshake
     * throws at once) and makes later connections fail immediately. The
     * caller discards the result.
     */
    void cancel() {
        cancelled = true;
        Socket s = current;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    /** Creates a socket registered for cancel(). */
    private Socket newSocket() throws java.io.IOException {
        if (cancelled) throw new java.io.IOException("cancelled");
        Socket s = new Socket();
        current = s;
        if (cancelled) s.close(); // cancel() raced with us
        return s;
    }

    /** Subjects of the CA certificates in the system (not user-installed) trust store. */
    private final IssuerCheck issuers = new IssuerCheck();
    private int userCaCount;
    private String trustStoreError;

    TlsProbe() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidCAStore");
            ks.load(null, null);
            for (Enumeration<String> e = ks.aliases(); e.hasMoreElements(); ) {
                String alias = e.nextElement();
                Certificate c = ks.getCertificate(alias);
                if (!(c instanceof X509Certificate)) continue;
                if (alias.startsWith("system:")) {
                    issuers.addSystemCa((X509Certificate) c);
                } else if (alias.startsWith("user:")) {
                    userCaCount++;
                }
            }
        } catch (Exception e) {
            trustStoreError = describe(e);
        }
    }

    /** A summary of the device and its TLS stack, for the top of the report. */
    String environmentReport(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")")
                .append(", security patch ").append(Build.VERSION.SECURITY_PATCH).append('\n');
        sb.append("Build: ").append(Build.FINGERPRINT).append('\n');
        try {
            Provider p = SSLContext.getDefault().getProvider();
            sb.append("Default TLS provider: ").append(p.getName())
                    .append(' ').append(providerVersion(p)).append('\n');
        } catch (Exception e) {
            sb.append("Default TLS provider: error: ").append(describe(e)).append('\n');
        }
        // On Android 14+, the Conscrypt mainline module also carries the
        // updatable system CA store, so its version matters.
        sb.append("Conscrypt module: ").append(conscryptModuleVersion(context)).append('\n');
        sb.append("Google Play system update: ").append(systemUpdateVersion(context))
                .append('\n');
        if (trustStoreError != null) {
            sb.append("System CA store: error: ").append(trustStoreError).append('\n');
        } else {
            sb.append("System CA store: ").append(issuers.size())
                    .append(" system CAs, ").append(userCaCount)
                    .append(" user CAs (user CAs are not trusted by this app)\n");
        }
        sb.append(clientTlsCapabilities());
        sb.append("Time: ").append(formatDate(new java.util.Date())).append('\n');
        return sb.toString();
    }

    /**
     * The TLS versions and cipher suites a socket from the default factory
     * enables, i.e. what this device offers in the tests. Static and free of
     * Android APIs, so it can also run on the JVM.
     */
    static String clientTlsCapabilities() {
        try (SSLSocket s = (SSLSocket) HttpsURLConnection.getDefaultSSLSocketFactory()
                .createSocket()) {
            StringBuilder sb = new StringBuilder();
            sb.append("Client TLS versions enabled: ")
                    .append(String.join(", ", s.getEnabledProtocols())).append('\n');
            String[] suites = s.getEnabledCipherSuites();
            sb.append("Client cipher suites enabled (").append(suites.length)
                    .append(", in preference order):\n");
            for (String suite : suites) sb.append("  ").append(suite).append('\n');
            return sb.toString();
        } catch (Exception e) {
            return "Client TLS capabilities: error: " + describe(e) + "\n";
        }
    }

    /**
     * The mainline "Google Play system update" train, from the module
     * metadata package (Google builds), or the AOSP equivalent.
     */
    private static String systemUpdateVersion(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "none (mainline modules start with Android 10)";
        PackageManager pm = context.getPackageManager();
        for (String pkg : new String[] {
                "com.google.android.modulemetadata", "com.android.modulemetadata"}) {
            try {
                PackageInfo info = pm.getPackageInfo(pkg, 0);
                return pkg + " " + info.versionName + " (" + versionCode(info) + ")";
            } catch (PackageManager.NameNotFoundException ignored) {
                // try the next name
            }
        }
        return "not found";
    }

    @SuppressWarnings("deprecation") // versionCode is the only choice before Android 9
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation") // getVersionStr() is not in the Android API
    private static double providerVersion(Provider p) {
        return p.getVersion();
    }

    private static String conscryptModuleVersion(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "none (before Android 10, Conscrypt is part of the system image)";
        }
        PackageManager pm = context.getPackageManager();
        for (String pkg : new String[] {"com.google.android.conscrypt", "com.android.conscrypt"}) {
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.MATCH_APEX);
                return pkg + " " + versionCode(info);
            } catch (PackageManager.NameNotFoundException ignored) {
                // try the next name
            }
        }
        return "not found";
    }

    /**
     * Tests one address with the system defaults only: TCP connect, TLS
     * handshake through the default socket factory (system Conscrypt, system
     * trust store, network security config), then the default hostname
     * verifier. No HTTP request is sent.
     */
    Result probe(Address address) {
        String host = address.host;
        int port = address.port;
        StringBuilder sb = new StringBuilder();
        sb.append("== ").append(address).append('\n');

        Timing timing = new Timing();
        InetAddress ip = null;
        Certificate[] chain = null;
        Socket raw = null;
        try {
            raw = newSocket();
            // Resolve explicitly (rather than inside InetSocketAddress) so DNS
            // can be timed and the address reported. As before, the first
            // address returned is used.
            ip = InetAddress.getByName(host);
            timing.dnsDone();
            raw.connect(new InetSocketAddress(ip, port), TIMEOUT_MS);
            timing.tcpDone();
            raw.setSoTimeout(TIMEOUT_MS);
            // Passing the host name gives SNI and the hostname-aware trust check.
            SSLSocketFactory factory = HttpsURLConnection.getDefaultSSLSocketFactory();
            try (SSLSocket s = (SSLSocket) factory.createSocket(raw, host, port, true)) {
                s.startHandshake();
                SSLSession session = s.getSession();
                chain = session.getPeerCertificates();
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) {
                    throw new SSLPeerUnverifiedException("Hostname " + host
                            + " not verified: the certificate is for a different name");
                }
                timing.tlsDone();
                sb.append("Result: CONNECTED (TLS handshake and hostname check passed, ")
                        .append(timing.totalMs()).append(" ms)\n");
                appendConnection(sb, ip, timing);
                sb.append("Protocol: ").append(session.getProtocol()).append('\n');
                sb.append("Cipher: ").append(session.getCipherSuite()).append('\n');
                appendChain(sb, "Certificate chain sent by server", chain);
                return new Result(Category.CONNECTED,
                        "Connected — " + session.getProtocol(), sb.toString(),
                        session.getProtocol());
            }
        } catch (Exception e) {
            FailureClassifier.Failure failure = FailureClassifier.classify(e);
            sb.append("Result: ").append(failure.category == Category.REJECTED
                    ? "REJECTED" : "NO TLS RESULT (network problem)")
                    .append(" (").append(timing.totalMs()).append(" ms)\n");
            appendConnection(sb, timing.tcpReached() ? ip : null, timing);
            sb.append(failure.description()).append('\n');
            sb.append("Error: ").append(describeChain(e));
            if (chain != null) {
                // The handshake completed (e.g. hostname mismatch), so the
                // chain is already known.
                appendChain(sb, "Certificate chain sent by server", chain);
            } else if (failure.category == Category.REJECTED) {
                diagnose(sb, host, ip, port);
            }
            return new Result(failure.category, failure.summary(), sb.toString());
        } finally {
            if (raw != null) try { raw.close(); } catch (Exception ignored) { }
        }
    }

    /** "Address:" (if connected) and "Timing:" lines. */
    private static void appendConnection(StringBuilder sb, InetAddress ip, Timing timing) {
        if (ip != null) {
            sb.append("Address: ").append(ip.getHostAddress())
                    .append(ip instanceof Inet6Address ? " (IPv6)" : " (IPv4)").append('\n');
        }
        sb.append("Timing: ").append(timing).append('\n');
    }

    /**
     * Per-phase timing of one test. Phases not reached are omitted; the phase
     * in progress when a failure happened is reported as "failed after".
     */
    static final class Timing {
        private final long start = System.nanoTime();
        private long dns = -1, tcp = -1, tls = -1;

        void dnsDone() { dns = System.nanoTime(); }

        void tcpDone() { tcp = System.nanoTime(); }

        void tlsDone() { tls = System.nanoTime(); }

        boolean tcpReached() { return tcp >= 0; }

        long totalMs() {
            long end = tls >= 0 ? tls : System.nanoTime();
            return ms(start, end);
        }

        private static long ms(long from, long to) { return (to - from) / 1_000_000; }

        @Override public String toString() {
            long now = System.nanoTime();
            StringBuilder sb = new StringBuilder();
            if (dns < 0) return "DNS failed after " + ms(start, now) + " ms";
            sb.append("DNS ").append(ms(start, dns)).append(" ms (may be cached)");
            if (tcp < 0) return sb.append(", TCP failed after ").append(ms(dns, now))
                    .append(" ms").toString();
            sb.append(", TCP ").append(ms(dns, tcp)).append(" ms");
            if (tls < 0) return sb.append(", TLS failed after ").append(ms(tcp, now))
                    .append(" ms").toString();
            return sb.append(", TLS ").append(ms(tcp, tls)).append(" ms").toString();
        }
    }

    /**
     * After a failure, repeats the handshake with the system trust manager
     * wrapped so the certificate chain the server presented can be shown.
     * Trust decisions are still made by the system trust manager.
     */
    private void diagnose(StringBuilder sb, String host, InetAddress ip, int port) {
        try {
            TrustManagerFactory tmf =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            X509ExtendedTrustManager system = null;
            for (TrustManager tm : tmf.getTrustManagers()) {
                if (tm instanceof X509ExtendedTrustManager) {
                    system = (X509ExtendedTrustManager) tm;
                    break;
                }
            }
            if (system == null) {
                sb.append("(diagnostic: no system X509ExtendedTrustManager found)\n");
                return;
            }
            RecordingTrustManager recorder = new RecordingTrustManager(system);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[] {recorder}, null);

            Socket raw = newSocket();
            try {
                // Same address as the first connection, so both reach the same
                // server where possible (a load balancer may still differ).
                InetSocketAddress target = ip != null
                        ? new InetSocketAddress(ip, port) : new InetSocketAddress(host, port);
                raw.connect(target, TIMEOUT_MS);
                sb.append("Diagnostic handshake address: ")
                        .append(target.getAddress().getHostAddress())
                        .append(ip != null ? " (same as the first connection)" : "")
                        .append('\n');
                raw.setSoTimeout(TIMEOUT_MS);
                try (SSLSocket s = (SSLSocket) ctx.getSocketFactory()
                        .createSocket(raw, host, port, true)) {
                    s.startHandshake();
                    sb.append("Diagnostic handshake: succeeded on retry")
                            .append(" (the first failure may have been intermittent)\n");
                }
            } catch (Exception e) {
                sb.append("Diagnostic handshake: ").append(describe(e)).append('\n');
            } finally {
                try { raw.close(); } catch (Exception ignored) { }
            }
            if (recorder.chain != null) {
                appendChain(sb, "Certificate chain sent by server", recorder.chain);
            } else {
                sb.append("(server certificate chain was not received)\n");
            }
        } catch (Exception e) {
            sb.append("Diagnostic error: ").append(describe(e)).append('\n');
        }
    }

    private void appendChain(StringBuilder sb, String title, Certificate[] chain) {
        if (chain == null || chain.length == 0) return;
        sb.append(title).append(":\n");
        X509Certificate[] x509 = new X509Certificate[chain.length];
        for (int i = 0; i < chain.length; i++) {
            if (chain[i] instanceof X509Certificate) x509[i] = (X509Certificate) chain[i];
        }
        for (int i = 0; i < chain.length; i++) {
            if (!(chain[i] instanceof X509Certificate)) {
                sb.append("  [").append(i).append("] ").append(chain[i].getType()).append('\n');
                continue;
            }
            X509Certificate c = (X509Certificate) chain[i];
            String subject = c.getSubjectX500Principal().getName();
            String issuer = c.getIssuerX500Principal().getName();
            sb.append("  [").append(i).append("] subject: ").append(subject).append('\n');
            sb.append("      issuer:  ").append(issuer).append('\n');
            sb.append("      valid:   ").append(formatDate(c.getNotBefore()))
                    .append(" to ").append(formatDate(c.getNotAfter())).append('\n');
            sb.append("      issued by: ");
            if (trustStoreError == null) {
                sb.append(issuers.describe(x509, i));
            } else {
                sb.append("unknown (system CA store unavailable)");
            }
            sb.append('\n');
            sb.append("      serial:  ").append(CertIds.serial(c)).append('\n');
            try {
                sb.append("      SHA-256: ").append(CertIds.sha256(c)).append('\n');
            } catch (CertificateException e) {
                sb.append("      SHA-256: unavailable (").append(describe(e)).append(")\n");
            }
            sb.append("      SPKI SHA-256: ").append(CertIds.spkiSha256(c)).append('\n');
        }
    }

    private static String describeChain(Throwable t) {
        StringBuilder sb = new StringBuilder(describe(t)).append('\n');
        Set<Throwable> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        seen.add(t);
        for (Throwable c = t.getCause(); c != null && seen.add(c); c = c.getCause()) {
            sb.append("  caused by: ").append(describe(c)).append('\n');
        }
        return sb.toString();
    }

    private static String describe(Throwable t) {
        String msg = t.getMessage();
        return t.getClass().getName() + (msg != null ? ": " + msg : "");
    }

    private static String formatDate(java.util.Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(d);
    }

    /** The outcome of testing one endpoint. */
    static final class Result {
        final Category category;
        /** One line for the list row, e.g. "Rejected — untrusted root". */
        final String summary;
        /** Full multi-line report for the details screen and shared report. */
        final String report;
        /** The negotiated protocol (e.g. "TLSv1.3") if connected, else null. */
        final String protocol;

        Result(Category category, String summary, String report) {
            this(category, summary, report, null);
        }

        Result(Category category, String summary, String report, String protocol) {
            this.category = category;
            this.summary = summary;
            this.report = report;
            this.protocol = protocol;
        }
    }

    /** Records the server's chain, then defers the trust decision to the system trust manager. */
    // Every check is delegated unchanged to the platform trust manager; this
    // class only observes the chain, so it does not weaken validation.
    @SuppressLint("CustomX509TrustManager")
    private static final class RecordingTrustManager extends X509ExtendedTrustManager {
        private final X509ExtendedTrustManager delegate;
        volatile X509Certificate[] chain;

        RecordingTrustManager(X509ExtendedTrustManager delegate) {
            this.delegate = delegate;
        }

        @Override public void checkServerTrusted(X509Certificate[] c, String authType, Socket socket)
                throws CertificateException {
            chain = c;
            delegate.checkServerTrusted(c, authType, socket);
        }

        @Override public void checkServerTrusted(X509Certificate[] c, String authType, SSLEngine engine)
                throws CertificateException {
            chain = c;
            delegate.checkServerTrusted(c, authType, engine);
        }

        @Override public void checkServerTrusted(X509Certificate[] c, String authType)
                throws CertificateException {
            chain = c;
            delegate.checkServerTrusted(c, authType);
        }

        @Override public void checkClientTrusted(X509Certificate[] c, String authType, Socket socket)
                throws CertificateException {
            delegate.checkClientTrusted(c, authType, socket);
        }

        @Override public void checkClientTrusted(X509Certificate[] c, String authType, SSLEngine engine)
                throws CertificateException {
            delegate.checkClientTrusted(c, authType, engine);
        }

        @Override public void checkClientTrusted(X509Certificate[] c, String authType)
                throws CertificateException {
            delegate.checkClientTrusted(c, authType);
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            return delegate.getAcceptedIssuers();
        }
    }
}
