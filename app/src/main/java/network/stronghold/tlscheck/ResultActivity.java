package network.stronghold.tlscheck;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Full result for one endpoint, and the place for per-endpoint actions:
 * run again, edit, delete. Updates live while a test is running.
 */
public class ResultActivity extends Activity implements TestRunner.Listener {
    static final String EXTRA_ID = "endpoint_id";

    private TestRunner runner;
    private String id;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_result);
        setTitle(R.string.result_title);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        runner = TestRunner.get(this);
        id = getIntent().getStringExtra(EXTRA_ID);
    }

    @Override
    protected void onStart() {
        super.onStart();
        runner.addListener(this);
        onChanged();
    }

    @Override
    protected void onStop() {
        super.onStop();
        runner.removeListener(this);
    }

    private TestRunner.Entry entry() {
        return id == null ? null : runner.find(id);
    }

    @Override
    public void onChanged() {
        invalidateOptionsMenu();
        TestRunner.Entry e = entry();
        TextView verdict = findViewById(R.id.verdict);
        TextView address = findViewById(R.id.address);
        TextView expectation = findViewById(R.id.expectation);
        TextView report = findViewById(R.id.report);
        if (e == null) {
            verdict.setText(R.string.endpoint_deleted);
            address.setText("");
            expectation.setText("");
            report.setText("");
            return;
        }
        StatusViews.bind(e.status, (ImageView) findViewById(R.id.status_icon),
                (ProgressBar) findViewById(R.id.status_progress));
        verdict.setText(e.status.verdict);
        address.setText(e.endpoint.address);
        String expected = getString(e.endpoint.expectConnect
                ? R.string.expect_connect : R.string.expect_reject);
        if (e.endpoint.minTls != TlsVersion.NONE) {
            expected = getString(R.string.expect_with_min, expected, e.endpoint.minTls.label);
        }
        expectation.setText(getString(R.string.expected_result_value, expected));
        report.setText(e.result != null ? e.result.report : getString(R.string.no_result_yet));
    }

    // --- Action bar: Run again, Edit, Delete ---

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.result, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean exists = entry() != null;
        boolean enabled = exists && !runner.isRunning();
        for (int itemId : new int[] {R.id.action_rerun, R.id.action_edit, R.id.action_delete}) {
            MenuItem item = menu.findItem(itemId);
            item.setVisible(exists);
            item.setEnabled(enabled);
            if (item.getIcon() != null) item.getIcon().mutate().setAlpha(enabled ? 255 : 96);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        TestRunner.Entry e = entry();
        if (itemId == android.R.id.home) {
            finish();
        } else if (e == null) {
            return true;
        } else if (itemId == R.id.action_rerun) {
            if (EndpointDialogs.checkNotRunning(this, runner)) runner.runOne(id);
        } else if (itemId == R.id.action_edit) {
            if (EndpointDialogs.checkNotRunning(this, runner)) {
                startActivity(new Intent(this, EditEndpointActivity.class)
                        .putExtra(EditEndpointActivity.EXTRA_ID, id));
            }
        } else if (itemId == R.id.action_delete) {
            EndpointDialogs.confirmDelete(this, runner, e.endpoint, this::finish);
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }
}
