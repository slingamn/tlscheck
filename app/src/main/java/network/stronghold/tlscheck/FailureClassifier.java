package network.stronghold.tlscheck;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.PKIXReason;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

/**
 * Explains why a connection failed. Plain Java with no Android dependencies,
 * so it can be tested on the JVM.
 *
 * <p>Two separate decisions are made:
 * <ul>
 *   <li>The <b>category</b> (REJECTED or NETWORK), always from the exception
 *       types in the cause chain. Network causes are checked first: a timeout
 *       or DNS failure is a network problem even when wrapped in an SSL
 *       exception.
 *   <li>The short <b>reason</b> shown to the user, from the first of three
 *       layers that gives one: a structured {@link CertPathValidatorException}
 *       reason code, then a table of known Android / Conscrypt / BoringSSL
 *       message fragments, then the exception type.
 * </ul>
 * The reason never changes the category.
 */
final class FailureClassifier {
    private FailureClassifier() { }

    /** Where a short reason came from, shown so users can judge how much to trust it. */
    enum Source {
        REASON_CODE("Android's reason code"),
        MESSAGE("Android's error message"),
        EXCEPTION_TYPE("the exception type");

        final String description;

        Source(String description) {
            this.description = description;
        }
    }

    /** A plain-language reading of a connection failure. */
    static final class Failure {
        /** REJECTED or NETWORK. */
        final Category category;
        /** Short reason for the list row, e.g. "untrusted root". */
        final String label;
        final Source source;
        /** Extra detail for the details screen, or null. */
        final String note;

        Failure(Category category, String label, Source source, String note) {
            this.category = category;
            this.label = label;
            this.source = source;
            this.note = note;
        }

        /** One line for the list row, e.g. "Rejected — untrusted root". */
        String summary() {
            return (category == Category.REJECTED ? "Rejected — " : "No result — ") + label;
        }

        /** Line for the details screen and report. */
        String description() {
            return "Reason: " + label + " (from " + source.description + ")"
                    + (note != null ? "; " + note : "");
        }
    }

    /** Known message fragments, checked in order (case-insensitive). Only for TLS rejections. */
    private static final String[][] MESSAGES = {
        {"blocklisted", "distrusted certificate (blocklist)"},
        {"blacklisted", "distrusted certificate (blocklist)"},
        {"transparency", "certificate transparency check failed"},
        {"trust anchor for certification path not found", "untrusted root"},
        {"pin verification failed", "certificate pin mismatch"},
        {"tlsv1_alert_protocol_version", "no common TLS version"},
        {"unsupported_protocol", "no common TLS version"},
        {"no_shared_cipher", "no common cipher suite"},
        {"no_ciphers_available", "no common cipher suite"},
        {"sslv3_alert_handshake_failure", "server refused handshake"},
        {"tlsv1_unrecognized_name", "server doesn't recognize the host name"},
        {"wrong_version_number", "not a TLS server on this port"},
        {"connection reset", "connection reset during handshake"},
    };

    static Failure classify(Throwable e) {
        // Network problems: decided by type alone.
        if (hasCause(e, SocketTimeoutException.class)) {
            return network("timed out");
        }
        if (hasCause(e, UnknownHostException.class)) {
            return network("DNS lookup failed");
        }
        if (hasCause(e, ConnectException.class) || hasCause(e, NoRouteToHostException.class)) {
            return network("connection refused or unreachable");
        }

        String typeLabel = tlsTypeLabel(e);
        if (typeLabel == null) {
            if (e instanceof IllegalArgumentException) {
                return network("invalid address: " + e.getMessage());
            }
            if (messageContains(e, "connection reset")) {
                return new Failure(Category.NETWORK, "connection reset", Source.MESSAGE, null);
            }
            return network("connection error (" + e.getClass().getSimpleName() + ")");
        }

        // A TLS rejection: find the most specific reason available.
        CertPathValidatorException cpe = findCause(e, CertPathValidatorException.class);
        String note = null;
        if (cpe != null && cpe.getIndex() >= 0) {
            note = "at certificate " + cpe.getIndex() + " of the validated path";
        }
        String codeLabel = cpe == null ? null : reasonCodeLabel(cpe.getReason());
        if (codeLabel != null) {
            return new Failure(Category.REJECTED, codeLabel, Source.REASON_CODE, note);
        }
        String messageLabel = messageLabel(e);
        if (messageLabel != null) {
            return new Failure(Category.REJECTED, messageLabel, Source.MESSAGE, note);
        }
        return new Failure(Category.REJECTED, typeLabel, Source.EXCEPTION_TYPE, note);
    }

    /** The TLS reason from the exception types alone, or null if this isn't a TLS failure. */
    private static String tlsTypeLabel(Throwable e) {
        if (hasCause(e, CertificateExpiredException.class)) return "certificate expired";
        if (hasCause(e, CertificateNotYetValidException.class)) {
            return "certificate not yet valid (check the device clock)";
        }
        if (hasCause(e, CertPathValidatorException.class)) return "untrusted chain";
        if (hasCause(e, SSLPeerUnverifiedException.class)) return "hostname mismatch";
        if (hasCause(e, CertificateException.class)) return "certificate rejected (no reason given)";
        if (hasCause(e, SSLHandshakeException.class)) return "handshake failed";
        if (hasCause(e, SSLException.class)) return "TLS error";
        return null;
    }

    private static String reasonCodeLabel(CertPathValidatorException.Reason reason) {
        if (reason instanceof CertPathValidatorException.BasicReason) {
            switch ((CertPathValidatorException.BasicReason) reason) {
                case EXPIRED: return "certificate expired";
                case NOT_YET_VALID: return "certificate not yet valid (check the device clock)";
                case REVOKED: return "certificate revoked";
                case UNDETERMINED_REVOCATION_STATUS: return "revocation status unknown";
                case INVALID_SIGNATURE: return "invalid signature";
                case ALGORITHM_CONSTRAINED: return "weak algorithm";
                case UNSPECIFIED:
                default: return null;
            }
        }
        if (reason instanceof PKIXReason) {
            switch ((PKIXReason) reason) {
                case NO_TRUST_ANCHOR: return "untrusted root";
                case NAME_CHAINING: return "broken chain";
                case NOT_CA_CERT: return "issuer is not a CA";
                case INVALID_KEY_USAGE: return "invalid key usage";
                case PATH_TOO_LONG: return "chain too long";
                case INVALID_NAME: return "name constraint violated";
                case INVALID_POLICY: return "policy check failed";
                case UNRECOGNIZED_CRIT_EXT: return "unrecognized critical extension";
                default: return null;
            }
        }
        return null;
    }

    private static String messageLabel(Throwable e) {
        for (String[] entry : MESSAGES) {
            if (messageContains(e, entry[0])) return entry[1];
        }
        return null;
    }

    private static boolean messageContains(Throwable t, String fragment) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable c = t; c != null && seen.add(c); c = c.getCause()) {
            String m = c.getMessage();
            if (m != null && m.toLowerCase(Locale.ROOT).contains(fragment)) return true;
        }
        return false;
    }

    private static Failure network(String label) {
        return new Failure(Category.NETWORK, label, Source.EXCEPTION_TYPE, null);
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        return findCause(t, type) != null;
    }

    private static <T extends Throwable> T findCause(Throwable t, Class<T> type) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable c = t; c != null && seen.add(c); c = c.getCause()) {
            if (type.isInstance(c)) return type.cast(c);
        }
        return null;
    }
}
