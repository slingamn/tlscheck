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
 * chain: in particular, whether it was a network problem or a TLS problem.
 * Plain Java with no Android dependencies, so it can be tested on the JVM.
 */
final class FailureClassifier {
    private FailureClassifier() { }

    /** A plain-language reading of a connection failure. */
    static final class Failure {
        final String description;
        /** True if the TCP connection succeeded and the failure was in or after TLS. */
        final boolean reachedTls;

        Failure(String description, boolean reachedTls) {
            this.description = description;
            this.reachedTls = reachedTls;
        }
    }

    /**
     * Classifies a failure by the exception types in its cause chain. The most
     * specific certificate errors are checked first, because they arrive
     * wrapped in SSLHandshakeException.
     */
    static Failure classify(Throwable e) {
        if (hasCause(e, CertificateExpiredException.class)) {
            return new Failure("TLS: certificate has expired", true);
        }
        if (hasCause(e, CertificateNotYetValidException.class)) {
            return new Failure("TLS: certificate is not yet valid (check the device clock)", true);
        }
        if (hasCause(e, CertPathValidatorException.class)) {
            return new Failure("TLS: certificate chain not trusted by the system"
                    + " (e.g. root CA missing from the trust store, or incomplete chain)", true);
        }
        if (hasCause(e, SSLPeerUnverifiedException.class)) {
            return new Failure("TLS: certificate does not match the hostname", true);
        }
        if (hasCause(e, CertificateException.class)) {
            return new Failure("TLS: certificate rejected", true);
        }
        if (hasCause(e, SSLHandshakeException.class)) {
            return new Failure("TLS: handshake failed"
                    + " (e.g. no common protocol version or cipher suite, or a server alert)", true);
        }
        if (hasCause(e, SSLException.class)) {
            return new Failure("TLS: error after or during the handshake", true);
        }
        if (hasCause(e, UnknownHostException.class)) {
            return new Failure("Network: DNS lookup failed (TLS was never attempted)", false);
        }
        if (hasCause(e, ConnectException.class) || hasCause(e, NoRouteToHostException.class)) {
            return new Failure("Network: TCP connection refused or unreachable"
                    + " (TLS was never attempted)", false);
        }
        if (hasCause(e, SocketTimeoutException.class)) {
            // A timeout may happen while connecting or mid-handshake; run the
            // diagnostic handshake to find out which.
            return new Failure("Network: timed out (during connect or TLS handshake)", true);
        }
        if (e instanceof IllegalArgumentException) {
            return new Failure("Invalid endpoint", false);
        }
        return new Failure("Other: " + e.getClass().getSimpleName()
                + " (see error below)", true);
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable c = t; c != null && seen.add(c); c = c.getCause()) {
            if (type.isInstance(c)) return true;
        }
        return false;
    }
}
