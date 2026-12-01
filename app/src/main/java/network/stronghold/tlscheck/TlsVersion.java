package network.stronghold.tlscheck;

/**
 * A required minimum TLS version for an endpoint. The handshake itself always
 * uses the system defaults; the minimum is checked against the protocol that
 * was negotiated. Plain Java, testable on the JVM.
 */
enum TlsVersion {
    NONE("none", "No required minimum", 0),
    TLS_1_2("TLSv1.2", "TLS 1.2", 2),
    TLS_1_3("TLSv1.3", "TLS 1.3", 3);

    /** Stored in JSON; for real versions also the JSSE protocol name. */
    final String key;
    /** Shown to the user. */
    final String label;
    private final int rank;

    TlsVersion(String key, String label, int rank) {
        this.key = key;
        this.label = label;
        this.rank = rank;
    }

    /** Whether a negotiated JSSE protocol name (e.g. "TLSv1.2") meets this minimum. */
    boolean isMetBy(String protocol) {
        if (this == NONE) return true;
        return rankOf(protocol) >= rank;
    }

    /** JSSE protocol name -> rank; anything unrecognized (incl. SSLv3) ranks lowest. */
    private static int rankOf(String protocol) {
        if (protocol == null) return -1;
        switch (protocol) {
            case "TLSv1": return 0;
            case "TLSv1.1": return 1;
            case "TLSv1.2": return 2;
            case "TLSv1.3": return 3;
            default: return -1;
        }
    }

    static TlsVersion fromKey(String key) {
        for (TlsVersion v : values()) if (v.key.equals(key)) return v;
        throw new IllegalArgumentException("unknown minimum TLS version: " + key);
    }
}
