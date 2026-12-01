package network.stronghold.tlscheck;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/**
 * One endpoint to test: an address, whether a TLS connection is expected to
 * succeed, and a minimum negotiated TLS version.
 */
final class Endpoint {
    /** Stable identity for the list and details screen; not shown to the user. */
    final String id;
    final String address;
    final boolean expectConnect;
    final TlsVersion minTls;

    Endpoint(String id, String address, boolean expectConnect, TlsVersion minTls) {
        this.id = id;
        this.address = address;
        this.expectConnect = expectConnect;
        this.minTls = minTls;
    }

    static Endpoint create(String address, boolean expectConnect, TlsVersion minTls) {
        return new Endpoint(UUID.randomUUID().toString(), address, expectConnect, minTls);
    }

    Endpoint withChanges(String newAddress, boolean newExpectConnect, TlsVersion newMinTls) {
        return new Endpoint(id, newAddress, newExpectConnect, newMinTls);
    }

    /** E.g. "connect", "reject (minimum TLS 1.3)". */
    String expectationText() {
        String base = expectConnect ? "connect" : "reject";
        return minTls == TlsVersion.NONE ? base : base + " (minimum " + minTls.label + ")";
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject()
                .put("id", id)
                .put("address", address)
                .put("expect", expectConnect ? "connect" : "reject")
                .put("minTls", minTls.key);
    }

    /** Reads an entry; a missing id (as in the bundled defaults) gets a fresh one. */
    static Endpoint fromJson(JSONObject o) throws JSONException {
        String expect = o.getString("expect");
        if (!expect.equals("connect") && !expect.equals("reject")) {
            throw new JSONException("expect must be \"connect\" or \"reject\": " + expect);
        }
        String id = o.optString("id", "");
        if (id.isEmpty()) id = UUID.randomUUID().toString();
        TlsVersion minTls;
        try {
            minTls = TlsVersion.fromKey(o.optString("minTls", TlsVersion.NONE.key));
        } catch (IllegalArgumentException e) {
            throw new JSONException(e.getMessage());
        }
        return new Endpoint(id, o.getString("address"), expect.equals("connect"), minTls);
    }
}
