package network.stronghold.tlscheck;

/** The state shown for an endpoint: what happened, judged against what was expected. */
enum Status {
    NOT_RUN("Not run yet", false, false),
    RUNNING("Running…", false, false),
    NETWORK("Network problem: no TLS result", false, false),
    PASS_CONNECTED("Pass: connected, as expected", true, false),
    PASS_REJECTED("Pass: rejected, as expected", true, false),
    FAIL_REJECTED("FAIL: rejected, but should have connected", false, true),
    FAIL_CONNECTED("FAIL: connected, but should have been rejected", false, true);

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
     */
    static Status evaluate(boolean expectConnect, Category category) {
        switch (category) {
            case CONNECTED:
                return expectConnect ? PASS_CONNECTED : FAIL_CONNECTED;
            case REJECTED:
                return expectConnect ? FAIL_REJECTED : PASS_REJECTED;
            case NETWORK:
            default:
                return NETWORK;
        }
    }
}
