package network.stronghold.tlscheck;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Saves the endpoint list as JSON in SharedPreferences; defaults come from res/raw. */
final class EndpointStore {
    private static final String TAG = "EndpointStore";
    private static final String PREFS = "tlscheck";
    private static final String KEY = "endpoints_v2";
    /** The free-text list used by version 1 of the app; no longer read. */
    private static final String OLD_KEY = "endpoints";

    private final Context context;

    EndpointStore(Context context) {
        this.context = context.getApplicationContext();
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    List<Endpoint> load() {
        SharedPreferences prefs = prefs();
        if (prefs.contains(OLD_KEY)) prefs.edit().remove(OLD_KEY).apply();
        String json = prefs.getString(KEY, null);
        if (json != null) {
            try {
                return parse(json);
            } catch (JSONException e) {
                Log.w(TAG, "Saved endpoint list is unreadable; using defaults", e);
            }
        }
        return defaults();
    }

    void save(List<Endpoint> endpoints) {
        JSONArray array = new JSONArray();
        try {
            for (Endpoint e : endpoints) array.put(e.toJson());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs().edit().putString(KEY, array.toString()).apply();
    }

    List<Endpoint> defaults() {
        try (InputStream in = context.getResources().openRawResource(R.raw.default_endpoints)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return parse(out.toString(StandardCharsets.UTF_8.name()));
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Bundled default endpoints are invalid", e);
        }
    }

    private static List<Endpoint> parse(String json) throws JSONException {
        JSONArray array = new JSONArray(json);
        List<Endpoint> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            list.add(Endpoint.fromJson(array.getJSONObject(i)));
        }
        return list;
    }
}
