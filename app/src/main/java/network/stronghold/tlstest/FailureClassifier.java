package network.stronghold.tlstest;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

/**
 * Explains why a connection failed, from the exception types in its cause
 * chain: in particular, whether it was a network problem or a TLS rejection.
 * Plain Java with no Android dependencies, so it can be tested on the JVM.
 */
final class FailureClassifier {
    private FailureClassifier() { }

    /** A plain-language reading of a connection failure. */
    static final class Failure {
        /** Short label for the list row, e.g. "untrusted chain". */
        final String label;
        /** Longer explanation for the details screen and report. */
        final String description;
        /** REJECTED or NETWORK. */
        final Category category;

        Failure(Category category, String label, String description) {
            this.category = category;
            this.label = label;
            this.description = description;
        }
    }

    /**
     * Classifies a failure by the exception types in its cause chain.
     * Network causes are checked first: a timeout or DNS failure is a network
     * problem even when it surfaces wrapped in an SSL exception. Among TLS
     * causes, the most specific certificate errors are checked first, because
     * they arrive wrapped in SSLHandshakeException.
     */
    static Failure classify(Throwable e) {
        if (hasCause(e, SocketTimeoutException.class)) {
            return network("timed out", "Network: timed out (during connect or TLS handshake)");
        }
        if (hasCause(e, UnknownHostException.class)) {
            return network("DNS lookup failed", "Network: DNS lookup failed (TLS was never attempted)");
        }
        if (hasCause(e, ConnectException.class) || hasCause(e, NoRouteToHostException.class)) {
            return network("connection refused or unreachable",
                    "Network: TCP connection refused or unreachable (TLS was never attempted)");
        }
        if (hasCause(e, CertificateExpiredException.class)) {
            return tls("certificate expired", "TLS: certificate has expired");
        }
        if (hasCause(e, CertificateNotYetValidException.class)) {
            return tls("certificate not yet valid",
                    "TLS: certificate is not yet valid (check the device clock)");
        }
        if (hasCause(e, CertPathValidatorException.class)) {
            return tls("untrusted chain", "TLS: certificate chain not trusted by the system"
                    + " (e.g. root CA missing from the trust store, a distrusted CA,"
                    + " or an incomplete chain)");
        }
        if (hasCause(e, SSLPeerUnverifiedException.class)) {
            return tls("hostname mismatch", "TLS: certificate does not match the hostname");
        }
        if (hasCause(e, CertificateException.class)) {
            return tls("certificate rejected", "TLS: certificate rejected");
        }
        if (hasCause(e, SSLHandshakeException.class)) {
            return tls("handshake failed", "TLS: handshake failed"
                    + " (e.g. no common protocol version or cipher suite, or a server alert)");
        }
        if (hasCause(e, SSLException.class)) {
            return tls("TLS error", "TLS: error during the handshake");
        }
        if (e instanceof IllegalArgumentException) {
            return network("invalid address", "Invalid address: " + e.getMessage());
        }
        return network("connection error: " + e.getClass().getSimpleName(),
                "Network: connection error before the TLS handshake completed"
                        + " (see error below)");
    }

    private static Failure network(String label, String description) {
        return new Failure(Category.NETWORK, label, description);
    }

    private static Failure tls(String label, String description) {
        return new Failure(Category.REJECTED, label, description);
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable c = t; c != null && seen.add(c); c = c.getCause()) {
            if (type.isInstance(c)) return true;
        }
        return false;
    }
}
