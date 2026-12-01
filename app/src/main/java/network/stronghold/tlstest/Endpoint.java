package network.stronghold.tlstest;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** One endpoint to test: an address and whether a TLS connection is expected to succeed. */
final class Endpoint {
    /** Stable identity for the list and details screen; not shown to the user. */
    final String id;
    final String address;
    final boolean expectConnect;

    Endpoint(String id, String address, boolean expectConnect) {
        this.id = id;
        this.address = address;
        this.expectConnect = expectConnect;
    }

    static Endpoint create(String address, boolean expectConnect) {
        return new Endpoint(UUID.randomUUID().toString(), address, expectConnect);
    }

    Endpoint withChanges(String newAddress, boolean newExpectConnect) {
        return new Endpoint(id, newAddress, newExpectConnect);
    }

    String expectationLabel() {
        return expectConnect ? "expect connect" : "expect reject";
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject()
                .put("id", id)
                .put("address", address)
                .put("expect", expectConnect ? "connect" : "reject");
    }

    /** Reads an entry; a missing id (as in the bundled defaults) gets a fresh one. */
    static Endpoint fromJson(JSONObject o) throws JSONException {
        String expect = o.getString("expect");
        if (!expect.equals("connect") && !expect.equals("reject")) {
            throw new JSONException("expect must be \"connect\" or \"reject\": " + expect);
        }
        String id = o.optString("id", "");
        if (id.isEmpty()) id = UUID.randomUUID().toString();
        return new Endpoint(id, o.getString("address"), expect.equals("connect"));
    }
}
