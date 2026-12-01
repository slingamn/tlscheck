package network.stronghold.tlstest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements TestRunner.Listener {
    private TestRunner runner;
    private final EntryAdapter adapter = new EntryAdapter();
    private TextView summary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        runner = TestRunner.get(this);

        summary = findViewById(R.id.summary);
        ListView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));
        list.setOnItemClickListener((parent, view, position, id) -> {
            Intent intent = new Intent(this, ResultActivity.class);
            intent.putExtra(ResultActivity.EXTRA_ID, adapter.getItem(position).endpoint.id);
            startActivity(intent);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            showEntryMenu(adapter.getItem(position).endpoint);
            return true;
        });
        findViewById(R.id.add).setOnClickListener(v -> {
            if (checkNotRunning()) showEditDialog(null);
        });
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
        adapter.setEntries(runner.entries());
        int[] c = runner.counts();
        summary.setText(getString(runner.isRunning() ? R.string.summary_running : R.string.summary,
                c[0], c[1], c[2], c[3]));
        invalidateOptionsMenu();
    }

    // --- Action bar ---

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean running = runner.isRunning();
        MenuItem run = menu.findItem(R.id.action_run);
        run.setEnabled(!running);
        run.getIcon().mutate().setAlpha(running ? 96 : 255);
        menu.findItem(R.id.action_reset).setEnabled(!running);
        menu.findItem(R.id.action_share).setEnabled(!running && runner.hasResults());
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_run) {
            runner.runAll();
        } else if (id == R.id.action_info) {
            startActivity(new Intent(this, SystemInfoActivity.class));
        } else if (id == R.id.action_share) {
            share();
        } else if (id == R.id.action_reset) {
            confirmReset();
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void share() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "TLS Test report");
        send.putExtra(Intent.EXTRA_TEXT, runner.shareReport());
        startActivity(Intent.createChooser(send, getString(R.string.share_chooser)));
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.reset_confirm_title)
                .setMessage(R.string.reset_confirm)
                .setPositiveButton(R.string.reset, (d, w) -> {
                    if (checkNotRunning()) runner.resetToDefaults();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // --- Editing ---

    private boolean checkNotRunning() {
        if (runner.isRunning()) {
            Toast.makeText(this, R.string.wait_for_run, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void showEntryMenu(Endpoint endpoint) {
        String[] items = {getString(R.string.edit), getString(R.string.delete)};
        new AlertDialog.Builder(this)
                .setTitle(endpoint.address)
                .setItems(items, (d, which) -> {
                    if (!checkNotRunning()) return;
                    if (which == 0) showEditDialog(endpoint);
                    else confirmDelete(endpoint);
                })
                .show();
    }

    private void confirmDelete(Endpoint endpoint) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_confirm, endpoint.address))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    if (checkNotRunning()) runner.delete(endpoint.id);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Add (existing == null) or edit dialog. Stays open while the address is invalid. */
    private void showEditDialog(Endpoint existing) {
        View form = LayoutInflater.from(this).inflate(R.layout.dialog_endpoint, null);
        EditText address = form.findViewById(R.id.address);
        RadioGroup expect = form.findViewById(R.id.expect);
        if (existing != null) {
            address.setText(existing.address);
            expect.check(existing.expectConnect ? R.id.expect_connect : R.id.expect_reject);
        } else {
            expect.check(R.id.expect_connect);
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? R.string.add_endpoint : R.string.edit_endpoint)
                .setView(form)
                .setPositiveButton(existing == null ? R.string.add : R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String text = address.getText().toString().trim();
                    try {
                        Address.parse(text);
                    } catch (IllegalArgumentException e) {
                        address.setError(e.getMessage());
                        return;
                    }
                    if (!checkNotRunning()) return;
                    boolean connect = expect.getCheckedRadioButtonId() == R.id.expect_connect;
                    if (existing == null) runner.add(Endpoint.create(text, connect));
                    else runner.update(existing.withChanges(text, connect));
                    dialog.dismiss();
                }));
        dialog.show();
    }

    // --- List ---

    private final class EntryAdapter extends BaseAdapter {
        private List<TestRunner.Entry> entries = new ArrayList<>();

        void setEntries(List<TestRunner.Entry> entries) {
            this.entries = entries;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return entries.size(); }

        @Override public TestRunner.Entry getItem(int position) { return entries.get(position); }

        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null ? convertView
                    : LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.item_endpoint, parent, false);
            TestRunner.Entry e = getItem(position);
            ImageView icon = row.findViewById(R.id.status_icon);
            ProgressBar progress = row.findViewById(R.id.status_progress);
            StatusViews.bind(e.status, icon, progress);
            ((TextView) row.findViewById(R.id.address)).setText(e.endpoint.address);
            String detail = e.endpoint.expectationLabel();
            if (e.result != null) detail += " · " + e.result.summary;
            else if (e.status == Status.RUNNING) detail += " · testing…";
            ((TextView) row.findViewById(R.id.detail)).setText(detail);
            return row;
        }
    }
}
