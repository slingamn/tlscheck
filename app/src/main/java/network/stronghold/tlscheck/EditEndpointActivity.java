package network.stronghold.tlscheck;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen editor for adding an endpoint (no extra) or editing one
 * (EXTRA_ID). Save is in the action bar; Back or Up cancels, asking first if
 * there are unsaved changes.
 */
public class EditEndpointActivity extends Activity {
    static final String EXTRA_ID = "endpoint_id";

    private TestRunner runner;
    /** The entry being edited, or null when adding. */
    private Endpoint existing;
    private EditText address;
    private RadioGroup expect;
    private Spinner minTls;
    /** Values the screen started with, to detect unsaved changes. */
    private String initialAddress;
    private int initialExpect;
    private TlsVersion initialMinTls;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_endpoint);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        runner = TestRunner.get(this);
        address = findViewById(R.id.address);
        expect = findViewById(R.id.expect);
        minTls = findViewById(R.id.min_tls);
        List<String> labels = new ArrayList<>();
        for (TlsVersion v : TlsVersion.values()) labels.add(v.label);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        minTls.setAdapter(adapter);

        String id = getIntent().getStringExtra(EXTRA_ID);
        if (id != null) {
            TestRunner.Entry entry = runner.find(id);
            if (entry == null) {
                Toast.makeText(this, R.string.endpoint_deleted, Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            existing = entry.endpoint;
        }
        setTitle(existing == null ? R.string.add_endpoint : R.string.edit_endpoint);

        initialAddress = existing == null ? "" : existing.address;
        initialExpect = existing == null || existing.expectConnect
                ? R.id.expect_connect : R.id.expect_reject;
        initialMinTls = existing == null ? TlsVersion.NONE : existing.minTls;
        if (savedInstanceState == null) {
            // On rotation the views restore what the user typed by themselves.
            address.setText(initialAddress);
            address.setSelection(initialAddress.length());
            expect.check(initialExpect);
            minTls.setSelection(initialMinTls.ordinal());
        }
    }

    private TlsVersion selectedMinTls() {
        return TlsVersion.values()[minTls.getSelectedItemPosition()];
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.edit, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_save) {
            save();
            return true;
        } else if (id == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    @SuppressWarnings("deprecation") // the replacement callback API needs API 33
    public void onBackPressed() {
        if (!hasChanges()) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(R.string.discard_changes)
                .setPositiveButton(R.string.discard, (d, w) -> finish())
                .setNegativeButton(R.string.keep_editing, null)
                .show();
    }

    private boolean hasChanges() {
        return !address.getText().toString().trim().equals(initialAddress)
                || expect.getCheckedRadioButtonId() != initialExpect
                || selectedMinTls() != initialMinTls;
    }

    private void save() {
        String text = address.getText().toString().trim();
        try {
            Address.parse(text);
        } catch (IllegalArgumentException e) {
            address.setError(e.getMessage());
            address.requestFocus();
            return;
        }
        if (!EndpointDialogs.checkNotRunning(this, runner)) return;
        boolean connect = expect.getCheckedRadioButtonId() == R.id.expect_connect;
        TlsVersion min = selectedMinTls();
        if (existing == null) {
            runner.add(Endpoint.create(text, connect, min));
        } else if (runner.find(existing.id) != null) {
            runner.update(existing.withChanges(text, connect, min));
        }
        finish();
    }
}
