package network.stronghold.tlscheck;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity implements TestRunner.Listener {
    private TestRunner runner;
    private final EntryAdapter adapter = new EntryAdapter();
    private final ItemTouchHelper dragHelper = new ItemTouchHelper(new DragCallback());
    private TextView summary;
    private TextView empty;
    private RecyclerView list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        runner = TestRunner.get(this);

        summary = findViewById(R.id.summary);
        empty = findViewById(R.id.empty);
        list = findViewById(R.id.list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
        list.setAdapter(adapter);
        dragHelper.attachToRecyclerView(list);
        findViewById(R.id.add).setOnClickListener(v -> {
            if (EndpointDialogs.checkNotRunning(this, runner)) {
                startActivity(new Intent(this, EditEndpointActivity.class));
            }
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
        boolean isEmpty = adapter.getItemCount() == 0;
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        list.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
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
        // While running, the Run all button becomes Stop (dimmed once tapped,
        // until the run has wound down).
        MenuItem run = menu.findItem(R.id.action_run);
        run.setTitle(running ? R.string.action_stop : R.string.action_run);
        run.setIcon(running ? R.drawable.ic_action_stop : R.drawable.ic_action_run);
        boolean enabled = !runner.isStopping();
        run.setEnabled(enabled);
        run.getIcon().mutate().setAlpha(enabled ? 255 : 96);
        menu.findItem(R.id.action_reset).setEnabled(!running);
        menu.findItem(R.id.action_share).setEnabled(!running && runner.hasResults());
        menu.findItem(R.id.action_save_report).setEnabled(!running && runner.hasResults());
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_run) {
            if (runner.isRunning()) runner.stop();
            else runner.runAll();
        } else if (id == R.id.action_info) {
            startActivity(new Intent(this, SystemInfoActivity.class));
        } else if (id == R.id.action_share) {
            share();
        } else if (id == R.id.action_save_report) {
            saveReport();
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
        send.putExtra(Intent.EXTRA_SUBJECT, "TLS Check report");
        send.putExtra(Intent.EXTRA_TEXT, runner.shareReport());
        startActivity(Intent.createChooser(send, getString(R.string.share_chooser)));
    }

    private void saveReport() {
        String text = runner.shareReport();
        Context app = getApplicationContext();
        new Thread(() -> {
            String message;
            try {
                message = app.getString(R.string.report_saved, ReportSaver.save(app, text));
            } catch (Exception e) {
                message = app.getString(R.string.report_save_failed, e.getMessage());
            }
            String m = message;
            new Handler(Looper.getMainLooper()).post(
                    () -> Toast.makeText(app, m, Toast.LENGTH_LONG).show());
        }, "save-report").start();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.reset_confirm_title)
                .setMessage(R.string.reset_confirm)
                .setPositiveButton(R.string.reset, (d, w) -> {
                    if (EndpointDialogs.checkNotRunning(this, runner)) runner.resetToDefaults();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // --- List ---

    private void openDetails(TestRunner.Entry e) {
        startActivity(new Intent(this, ResultActivity.class)
                .putExtra(ResultActivity.EXTRA_ID, e.endpoint.id));
    }

    /** Moves via the runner (which saves); used by accessibility actions. */
    private boolean moveBy(int position, int delta) {
        int to = position + delta;
        if (runner.isRunning() || position == RecyclerView.NO_POSITION
                || to < 0 || to >= adapter.getItemCount()) {
            return false;
        }
        runner.move(position, to);
        return true;
    }

    private final class EntryAdapter extends RecyclerView.Adapter<RowHolder> {
        private List<TestRunner.Entry> entries = new ArrayList<>();
        /** Stable RecyclerView ids per endpoint id, so rows animate instead of flickering. */
        private final Map<String, Long> stableIds = new HashMap<>();

        EntryAdapter() {
            setHasStableIds(true);
        }

        @SuppressLint("NotifyDataSetChanged") // statuses can change anywhere in the list
        void setEntries(List<TestRunner.Entry> entries) {
            this.entries = entries;
            notifyDataSetChanged();
        }

        /** Live reordering while dragging; the runner is told on drop. */
        void moveLocally(int from, int to) {
            entries.add(to, entries.remove(from));
            notifyItemMoved(from, to);
        }

        @Override public int getItemCount() { return entries.size(); }

        @Override public long getItemId(int position) {
            String id = entries.get(position).endpoint.id;
            Long stable = stableIds.get(id);
            if (stable == null) {
                stable = (long) stableIds.size();
                stableIds.put(id, stable);
            }
            return stable;
        }

        @NonNull
        @Override
        public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RowHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_endpoint, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RowHolder holder, int position) {
            holder.bind(entries.get(position));
        }
    }

    private final class RowHolder extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final ProgressBar progress;
        private final TextView address;
        private final TextView detail;
        private final View handle;

        // The handle only starts a drag on touch; it has no click action of
        // its own. Keyboard/TalkBack users get Move up/down actions instead.
        @SuppressLint("ClickableViewAccessibility")
        RowHolder(View row) {
            super(row);
            icon = row.findViewById(R.id.status_icon);
            progress = row.findViewById(R.id.status_progress);
            address = row.findViewById(R.id.address);
            detail = row.findViewById(R.id.detail);
            handle = row.findViewById(R.id.drag_handle);

            row.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) openDetails(adapter.entries.get(pos));
            });
            handle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !runner.isRunning()) {
                    dragHelper.startDrag(this);
                }
                return false;
            });
            row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    int pos = getBindingAdapterPosition();
                    if (runner.isRunning() || pos == RecyclerView.NO_POSITION) return;
                    if (pos > 0) {
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                                R.id.action_move_up, getString(R.string.move_up)));
                    }
                    if (pos < adapter.getItemCount() - 1) {
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                                R.id.action_move_down, getString(R.string.move_down)));
                    }
                }

                @Override
                public boolean performAccessibilityAction(View host, int action, Bundle args) {
                    if (action == R.id.action_move_up) {
                        return moveBy(getBindingAdapterPosition(), -1);
                    } else if (action == R.id.action_move_down) {
                        return moveBy(getBindingAdapterPosition(), 1);
                    }
                    return super.performAccessibilityAction(host, action, args);
                }
            });
        }

        void bind(TestRunner.Entry e) {
            StatusViews.bind(e.status, icon, progress);
            address.setText(e.endpoint.address);
            detail.setText(rowDetail(e));
            // Invisible rather than gone, so rows don't shift when a run starts.
            handle.setVisibility(runner.isRunning() ? View.INVISIBLE : View.VISIBLE);
        }
    }

    /**
     * The row's second line: what happened and why. The expectation is only
     * mentioned when it explains the icon (a mismatch) or nothing has run.
     */
    private String rowDetail(TestRunner.Entry e) {
        if (e.status == Status.RUNNING) return getString(R.string.row_testing);
        if (e.result == null) {
            String text = getString(e.endpoint.expectConnect
                    ? R.string.row_not_run_connect : R.string.row_not_run_reject);
            if (e.endpoint.minTls != TlsVersion.NONE) {
                text = getString(R.string.row_with_min, text, e.endpoint.minTls.label);
            }
            return text;
        }
        if (e.status == Status.FAIL_CONNECTED) {
            return getString(R.string.row_expected_reject, e.result.summary);
        }
        if (e.status == Status.FAIL_REJECTED) {
            return getString(R.string.row_expected_connect, e.result.summary);
        }
        if (e.status == Status.FAIL_TLS_VERSION || e.status == Status.PASS_TLS_VERSION) {
            return getString(R.string.row_below_min, e.result.summary, e.endpoint.minTls.label);
        }
        return e.result.summary;
    }

    /** Up/down dragging from the handle only; no swipe, no long-press drag. */
    private final class DragCallback extends ItemTouchHelper.Callback {
        private int dragFrom = RecyclerView.NO_POSITION;
        private int dragTo = RecyclerView.NO_POSITION;

        @Override
        public int getMovementFlags(@NonNull RecyclerView rv,
                @NonNull RecyclerView.ViewHolder holder) {
            return runner.isRunning() ? 0
                    : makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override public boolean isLongPressDragEnabled() { return false; }

        @Override public boolean isItemViewSwipeEnabled() { return false; }

        @Override
        public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
                @NonNull RecyclerView.ViewHolder to) {
            int f = from.getBindingAdapterPosition();
            int t = to.getBindingAdapterPosition();
            if (f == RecyclerView.NO_POSITION || t == RecyclerView.NO_POSITION) return false;
            if (dragFrom == RecyclerView.NO_POSITION) dragFrom = f;
            dragTo = t;
            adapter.moveLocally(f, t);
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) { }

        @Override
        public void onSelectedChanged(RecyclerView.ViewHolder holder, int actionState) {
            super.onSelectedChanged(holder, actionState);
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && holder != null) {
                // Lift the row: opaque background and a shadow while dragging.
                holder.itemView.setBackgroundColor(themeColor(android.R.attr.colorBackground));
                holder.itemView.setElevation(8 * getResources().getDisplayMetrics().density);
            }
        }

        @Override
        public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
            super.clearView(rv, holder);
            holder.itemView.setElevation(0);
            holder.itemView.setBackground(themeDrawable(android.R.attr.selectableItemBackground));
            int from = dragFrom;
            int to = dragTo;
            dragFrom = dragTo = RecyclerView.NO_POSITION;
            if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION && from != to) {
                // Saves and refreshes the list (already in this order). Posted,
                // so the refresh doesn't happen inside RecyclerView's callback.
                rv.post(() -> runner.move(from, to));
            }
        }
    }

    private int themeColor(int attr) {
        TypedArray a = getTheme().obtainStyledAttributes(new int[] {attr});
        try {
            return a.getColor(0, 0);
        } finally {
            a.recycle();
        }
    }

    private Drawable themeDrawable(int attr) {
        TypedArray a = getTheme().obtainStyledAttributes(new int[] {attr});
        try {
            return a.getDrawable(0);
        } finally {
            a.recycle();
        }
    }
}
