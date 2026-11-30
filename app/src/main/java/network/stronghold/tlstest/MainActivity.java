package network.stronghold.tlstest;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String PREFS = "tlstest";
    private static final String KEY_ENDPOINTS = "endpoints";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EditText endpoints;
    private Button runButton;
    private TextView results;
    private ScrollView resultsScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        endpoints = findViewById(R.id.endpoints);
        runButton = findViewById(R.id.run);
        results = findViewById(R.id.results);
        resultsScroll = findViewById(R.id.results_scroll);

        if (savedInstanceState == null) {
            endpoints.setText(prefs().getString(KEY_ENDPOINTS, getString(R.string.default_endpoints)));
        }

        runButton.setOnClickListener(v -> runTests());
        findViewById(R.id.reset).setOnClickListener(v -> {
            endpoints.setText(getString(R.string.default_endpoints));
            saveEndpoints();
        });
        findViewById(R.id.share).setOnClickListener(v -> shareResults());
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveEndpoints();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void saveEndpoints() {
        prefs().edit().putString(KEY_ENDPOINTS, endpoints.getText().toString()).apply();
    }

    private void runTests() {
        saveEndpoints();
        final String[] lines = endpoints.getText().toString().split("\n");
        runButton.setEnabled(false);
        results.setText("");

        executor.execute(() -> {
            TlsProbe probe = new TlsProbe();
            append(probe.environmentReport(this) + "\n");
            int passed = 0, failed = 0;
            for (String line : lines) {
                URL url;
                try {
                    url = TlsProbe.parseEndpoint(line);
                } catch (Exception e) {
                    append("== " + line.trim() + "\nResult: INVALID ENDPOINT (" + e.getMessage() + ")\n\n");
                    failed++;
                    continue;
                }
                if (url == null) continue;
                append("Testing " + url.getHost() + ":" + url.getPort() + " ...\n");
                TlsProbe.Result r = probe.probe(url);
                if (r.ok) passed++; else failed++;
                replaceLastLine(r.report + "\n");
            }
            append("Summary: " + passed + " OK, " + failed + " FAILED\n");
            mainHandler.post(() -> runButton.setEnabled(true));
        });
    }

    private void append(String text) {
        mainHandler.post(() -> {
            results.append(text);
            resultsScroll.post(() -> resultsScroll.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }

    /** Replaces the trailing "Testing ..." progress line with the finished report. */
    private void replaceLastLine(String text) {
        mainHandler.post(() -> {
            CharSequence current = results.getText();
            int end = current.length();
            int start = end > 0 ? current.toString().lastIndexOf('\n', end - 2) + 1 : 0;
            results.setText(current.subSequence(0, start));
            results.append(text);
            resultsScroll.post(() -> resultsScroll.fullScroll(ScrollView.FOCUS_DOWN));
        });
    }

    private void shareResults() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "TLS Test results");
        send.putExtra(Intent.EXTRA_TEXT, results.getText().toString());
        startActivity(Intent.createChooser(send, getString(R.string.share)));
    }
}
