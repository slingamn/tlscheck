package network.stronghold.tlscheck;

/** What actually happened when an endpoint was tested. */
enum Category {
    /** The TLS handshake completed and the hostname check passed. */
    CONNECTED,
    /** TLS was refused: untrusted chain, expired, hostname mismatch, handshake failure. */
    REJECTED,
    /** No TLS verdict: DNS failure, TCP refused/unreachable, timeout, or other I/O error. */
    NETWORK,
    /** No verdict because the app itself failed unexpectedly while testing. */
    ERROR
}
