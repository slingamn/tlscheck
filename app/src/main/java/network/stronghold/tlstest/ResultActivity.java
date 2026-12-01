package network.stronghold.tlstest;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Full result for one endpoint; updates live if a run is in progress. */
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

    @Override
    public void onChanged() {
        TestRunner.Entry e = id == null ? null : runner.find(id);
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
        expectation.setText(e.endpoint.expectConnect
                ? getString(R.string.expect_connect) : getString(R.string.expect_reject));
        report.setText(e.result != null ? e.result.report : getString(R.string.no_result_yet));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
