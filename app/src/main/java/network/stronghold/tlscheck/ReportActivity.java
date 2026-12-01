package network.stronghold.tlscheck;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.TextView;

/** The full report, exactly as Share and Save send it, with Share and Save buttons. */
public class ReportActivity extends Activity {
    /** The report shown, or null while it's being built. */
    private String text;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_report);
        setTitle(R.string.report_title);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        TextView view = findViewById(R.id.report);
        TestRunner.get(this).buildReport(report -> {
            if (isDestroyed()) return;
            text = report;
            view.setText(report);
            invalidateOptionsMenu();
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.report, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean ready = text != null;
        menu.findItem(R.id.action_share).setEnabled(ready);
        menu.findItem(R.id.action_save_report).setEnabled(ready);
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        ReportActions.onActivityResult(this, requestCode, resultCode, data);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
        } else if (id == R.id.action_share && text != null) {
            ReportActions.share(this, text);
        } else if (id == R.id.action_save_report && text != null) {
            ReportActions.save(this, text);
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }
}
