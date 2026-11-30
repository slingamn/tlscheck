package network.stronghold.tlstest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.security.KeyStore;
import java.security.Provider;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * Tests TLS connectivity to an endpoint using only the platform TLS stack
 * (Conscrypt) and the platform trust store, exactly as an ordinary app would.
 */
final class TlsProbe {
    private static final int TIMEOUT_MS = 15_000;

    /** Subjects of the CA certificates in the system (not user-installed) trust store. */
    private final Set<String> systemCaSubjects = new HashSet<>();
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
                    systemCaSubjects.add(((X509Certificate) c).getSubjectX500Principal().getName());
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
        if (trustStoreError != null) {
            sb.append("System CA store: error: ").append(trustStoreError).append('\n');
        } else {
            sb.append("System CA store: ").append(systemCaSubjects.size())
                    .append(" system CAs, ").append(userCaCount)
                    .append(" user CAs (user CAs are not trusted by this app)\n");
        }
        sb.append("Time: ").append(formatDate(new java.util.Date())).append('\n');
        return sb.toString();
    }

    @SuppressWarnings("deprecation") // getVersionStr() is not in the Android API
    private static double providerVersion(Provider p) {
        return p.getVersion();
    }

    private static String conscryptModuleVersion(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : new String[] {"com.google.android.conscrypt", "com.android.conscrypt"}) {
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.MATCH_APEX);
                return pkg + " " + info.getLongVersionCode();
            } catch (PackageManager.NameNotFoundException ignored) {
                // try the next name
            }
        }
        return "not found";
    }

    /** Parses one endpoint line into an https URL, or returns null for blank/comment lines. */
    static URL parseEndpoint(String line) throws Exception {
        int hash = line.indexOf('#');
        if (hash >= 0) line = line.substring(0, hash);
        line = line.trim();
        if (line.isEmpty()) return null;
        if (!line.contains("://")) line = "https://" + line;
        URI uri = new URI(line);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("only https:// URLs are supported");
        }
        if (uri.getHost() == null) throw new IllegalArgumentException("no host in " + line);
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        int port = uri.getPort() == -1 ? 443 : uri.getPort();
        return new URL("https", uri.getHost(), port, path);
    }

    /** Runs the test against one endpoint and returns a human-readable report. */
    Result probe(URL url) {
        StringBuilder sb = new StringBuilder();
        String host = url.getHost();
        int port = url.getPort();
        sb.append("== ").append(host).append(':').append(port).append('\n');
        sb.append("URL: ").append(url).append('\n');

        long start = System.nanoTime();
        RecordingSocketFactory factory =
                new RecordingSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory());
        HttpsURLConnection conn = null;
        boolean ok;
        try {
            // Default system socket factory, trust store and hostname verifier;
            // the wrapper only records the socket so the session can be inspected.
            conn = (HttpsURLConnection) url.openConnection();
            conn.setSSLSocketFactory(factory);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "TLSTest/1.0");
            int code = conn.getResponseCode();
            long ms = (System.nanoTime() - start) / 1_000_000;
            sb.append("Result: OK (TLS handshake and hostname check passed; HTTP ")
                    .append(code).append(", ").append(ms).append(" ms)\n");
            SSLSocket s = factory.lastSocket;
            if (s != null) {
                SSLSession session = s.getSession();
                sb.append("Protocol: ").append(session.getProtocol()).append('\n');
                sb.append("Cipher: ").append(session.getCipherSuite()).append('\n');
            }
            appendChain(sb, "Certificate chain sent by server", conn.getServerCertificates());
            ok = true;
        } catch (Exception e) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            sb.append("Result: FAIL (").append(ms).append(" ms)\n");
            FailureClassifier.Failure failure = FailureClassifier.classify(e);
            sb.append("Failure type: ").append(failure.description).append('\n');
            sb.append("Error: ").append(describeChain(e));
            // The diagnostic handshake can only add information if the
            // connection got as far as TLS.
            if (failure.reachedTls) diagnose(sb, host, port);
            ok = false;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return new Result(ok, sb.toString());
    }

    /**
     * After a failure, repeats the handshake with the system trust manager
     * wrapped so the certificate chain the server presented can be shown.
     * Trust decisions are still made by the system trust manager.
     */
    private void diagnose(StringBuilder sb, String host, int port) {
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

            Socket raw = new Socket();
            try {
                raw.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
                raw.setSoTimeout(TIMEOUT_MS);
                try (SSLSocket s = (SSLSocket) ctx.getSocketFactory()
                        .createSocket(raw, host, port, true)) {
                    s.startHandshake();
                    sb.append("Diagnostic handshake: chain trusted by system trust manager")
                            .append(" (failure was likely hostname verification or HTTP-level)\n");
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
            if (trustStoreError == null) {
                sb.append("      issuer in system CA store: ")
                        .append(systemCaSubjects.contains(issuer) ? "yes" : "no").append('\n');
            }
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

    static final class Result {
        final boolean ok;
        final String report;

        Result(boolean ok, String report) {
            this.ok = ok;
            this.report = report;
        }
    }

    /** Delegates to the system socket factory, remembering the last socket it made. */
    private static final class RecordingSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        volatile SSLSocket lastSocket;

        RecordingSocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        private Socket record(Socket s) {
            if (s instanceof SSLSocket) lastSocket = (SSLSocket) s;
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose)
                throws java.io.IOException {
            return record(delegate.createSocket(s, host, port, autoClose));
        }

        @Override public Socket createSocket() throws java.io.IOException {
            return record(delegate.createSocket());
        }

        @Override public Socket createSocket(String host, int port) throws java.io.IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override public Socket createSocket(String host, int port, java.net.InetAddress localHost,
                int localPort) throws java.io.IOException {
            return record(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override public Socket createSocket(java.net.InetAddress host, int port)
                throws java.io.IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override public Socket createSocket(java.net.InetAddress address, int port,
                java.net.InetAddress localAddress, int localPort) throws java.io.IOException {
            return record(delegate.createSocket(address, port, localAddress, localPort));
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
