package network.stronghold.tlscheck;

/** The state shown for an endpoint: what happened, judged against what was expected. */
enum Status {
    NOT_RUN("Not run yet", false, false),
    RUNNING("Running…", false, false),
    NETWORK("Network problem: no TLS result", false, false),
    ERROR("No result: internal app error (see details)", false, false),
    PASS_CONNECTED("Pass: connected, as expected", true, false),
    PASS_REJECTED("Pass: rejected, as expected", true, false),
    PASS_TLS_VERSION("Pass: TLS version below the required minimum, as expected", true, false),
    FAIL_REJECTED("FAIL: rejected, but should have connected", false, true),
    FAIL_CONNECTED("FAIL: connected, but should have been rejected", false, true),
    FAIL_TLS_VERSION("FAIL: connected, but with a TLS version below the required minimum",
            false, true);

    final String verdict;
    final boolean passed;
    final boolean failed;

    Status(String verdict, boolean passed, boolean failed) {
        this.verdict = verdict;
        this.passed = passed;
        this.failed = failed;
    }

    /**
     * Judges an outcome against the expectation. A network problem is never a
     * pass, even for an entry expected to be rejected: only a TLS-level
     * rejection shows that the device refused the connection.
     *
     * <p>The minimum TLS version applies to every entry. It is checked against
     * the negotiated protocol after a successful handshake: a connection
     * below the minimum doesn't meet the requirement, so it fails an
     * expect-connect entry and satisfies an expect-reject entry.
     */
    static Status evaluate(boolean expectConnect, TlsVersion minTls, Category category,
            String protocol) {
        switch (category) {
            case CONNECTED:
                if (minTls.isMetBy(protocol)) {
                    return expectConnect ? PASS_CONNECTED : FAIL_CONNECTED;
                }
                return expectConnect ? FAIL_TLS_VERSION : PASS_TLS_VERSION;
            case REJECTED:
                return expectConnect ? FAIL_REJECTED : PASS_REJECTED;
            case ERROR:
                return ERROR;
            case NETWORK:
            default:
                return NETWORK;
        }
    }
}
