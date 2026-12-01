package network.stronghold.tlscheck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Process-wide holder for the endpoint list, each entry's latest status and
 * result, and the background test run. Living outside the activities lets a
 * run continue across screen rotation, and lets the details screen read
 * results by entry id. All state is read and changed on the main thread;
 * results live in memory only.
 */
final class TestRunner {
    interface Listener {
        void onChanged();
    }

    /** Status and (if finished) result for one entry. */
    static final class Entry {
        final Endpoint endpoint;
        final Status status;
        final TlsProbe.Result result;

        Entry(Endpoint endpoint, Status status, TlsProbe.Result result) {
            this.endpoint = endpoint;
            this.status = status;
            this.result = result;
        }
    }

    // Holds only the application context, which lives as long as the process.
    @SuppressLint("StaticFieldLeak")
    private static TestRunner instance;

    static TestRunner get(Context context) {
        if (instance == null) instance = new TestRunner(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final EndpointStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<Listener> listeners = new ArrayList<>();

    private final List<Endpoint> endpoints;
    private final Map<String, Status> statuses = new HashMap<>();
    private final Map<String, TlsProbe.Result> results = new HashMap<>();
    private boolean running;
    /** Set by stop(); read by the worker thread. */
    private volatile boolean stopRequested;
    /** The probe of the run in progress, for stop(). */
    private volatile TlsProbe currentProbe;
    /** System info captured at the start of the last run, for the shared report. */
    private String lastEnvironment;

    private TestRunner(Context context) {
        this.context = context;
        this.store = new EndpointStore(context);
        this.endpoints = new ArrayList<>(store.load());
    }

    void addListener(Listener l) { listeners.add(l); }

    void removeListener(Listener l) { listeners.remove(l); }

    private void notifyChanged() {
        for (Listener l : new ArrayList<>(listeners)) l.onChanged();
    }

    boolean isRunning() { return running; }

    boolean isStopping() { return running && stopRequested; }

    /**
     * Stops the run: aborts the test in progress (its row goes back to Not
     * run) and skips the rest. Finished results are kept.
     */
    void stop() {
        if (!running || stopRequested) return;
        stopRequested = true;
        TlsProbe probe = currentProbe;
        if (probe != null) probe.cancel();
        notifyChanged();
    }


    List<Entry> entries() {
        List<Entry> list = new ArrayList<>();
        for (Endpoint e : endpoints) list.add(entry(e));
        return list;
    }

    Entry find(String id) {
        for (Endpoint e : endpoints) if (e.id.equals(id)) return entry(e);
        return null;
    }

    private Entry entry(Endpoint e) {
        Status s = statuses.get(e.id);
        return new Entry(e, s == null ? Status.NOT_RUN : s, results.get(e.id));
    }

    // --- Editing (callers must check isRunning() first) ---

    void add(Endpoint e) {
        endpoints.add(e);
        saveAndNotify();
    }

    void update(Endpoint e) {
        for (int i = 0; i < endpoints.size(); i++) {
            if (endpoints.get(i).id.equals(e.id)) {
                endpoints.set(i, e);
                clearResult(e.id);
                break;
            }
        }
        saveAndNotify();
    }

    void delete(String id) {
        endpoints.removeIf(e -> e.id.equals(id));
        clearResult(id);
        saveAndNotify();
    }

    /** Moves the endpoint at index {@code from} to index {@code to}. */
    void move(int from, int to) {
        if (from == to || from < 0 || to < 0
                || from >= endpoints.size() || to >= endpoints.size()) {
            return;
        }
        endpoints.add(to, endpoints.remove(from));
        saveAndNotify();
    }

    void resetToDefaults() {
        endpoints.clear();
        endpoints.addAll(store.defaults());
        statuses.clear();
        results.clear();
        lastEnvironment = null;
        saveAndNotify();
    }

    private void clearResult(String id) {
        statuses.remove(id);
        results.remove(id);
    }

    private void saveAndNotify() {
        store.save(endpoints);
        notifyChanged();
    }

    // --- Running ---

    /** Tests every endpoint in order. */
    void runAll() {
        if (running) return;
        running = true;
        statuses.clear();
        results.clear();
        final List<Endpoint> snapshot = new ArrayList<>(endpoints);
        notifyChanged();
        executor.execute(() -> {
            try {
                TlsProbe probe = startProbe();
                String environment = environmentReport(probe);
                main.post(() -> lastEnvironment = environment);
                for (Endpoint e : snapshot) {
                    if (stopRequested) break;
                    runEndpoint(probe, e);
                }
            } finally {
                // Always end the run, even after an unexpected error.
                main.post(this::finishRun);
            }
        });
    }

    /** Tests a single endpoint again, keeping the other results. */
    void runOne(String id) {
        if (running) return;
        Endpoint target = null;
        for (Endpoint e : endpoints) if (e.id.equals(id)) target = e;
        if (target == null) return;
        running = true;
        clearResult(id);
        notifyChanged();
        final Endpoint e = target;
        final boolean needEnvironment = lastEnvironment == null;
        executor.execute(() -> {
            try {
                TlsProbe probe = startProbe();
                if (needEnvironment) {
                    String environment = environmentReport(probe);
                    main.post(() -> lastEnvironment = environment);
                }
                runEndpoint(probe, e);
            } finally {
                main.post(this::finishRun);
            }
        });
    }

    /** On the worker thread: system info, without letting an unexpected error end the run. */
    private String environmentReport(TlsProbe probe) {
        try {
            return probe.environmentReport(context);
        } catch (RuntimeException ex) {
            return "System info unavailable: " + ex + "\n";
        }
    }

    /** On the worker thread: a probe that stop() can cancel. */
    private TlsProbe startProbe() {
        TlsProbe probe = new TlsProbe();
        currentProbe = probe;
        if (stopRequested) probe.cancel(); // stop() came before the probe existed
        return probe;
    }

    /**
     * On the worker thread: marks the endpoint running, tests it, posts the
     * result. If the run was stopped meanwhile, the result (most likely an
     * error caused by the stop itself) is discarded and the row reset.
     */
    private void runEndpoint(TlsProbe probe, Endpoint e) {
        main.post(() -> {
            statuses.put(e.id, Status.RUNNING);
            notifyChanged();
        });
        TlsProbe.Result result;
        try {
            result = probe.probe(Address.parse(e.address));
        } catch (IllegalArgumentException ex) {
            FailureClassifier.Failure f = FailureClassifier.classify(ex);
            result = new TlsProbe.Result(Category.NETWORK, f.summary(),
                    "== " + e.address + "\nResult: NO TLS RESULT\n" + f.description() + "\n");
        } catch (RuntimeException ex) {
            // A bug in the app, not a TLS result: record it on this row and
            // carry on, rather than crashing the app or ending the run.
            StringWriter trace = new StringWriter();
            ex.printStackTrace(new PrintWriter(trace));
            result = new TlsProbe.Result(Category.ERROR,
                    "No result — app error (" + ex.getClass().getSimpleName() + ")",
                    "== " + e.address + "\nResult: NO RESULT (internal app error)\n"
                            + "Error: " + trace + "\n");
        }
        final TlsProbe.Result r = result;
        if (stopRequested) {
            main.post(() -> {
                clearResult(e.id);
                notifyChanged();
            });
            return;
        }
        main.post(() -> {
            statuses.put(e.id,
                    Status.evaluate(e.expectConnect, e.minTls, r.category, r.protocol));
            results.put(e.id, r);
            notifyChanged();
        });
    }

    private void finishRun() {
        // Rows still marked running (only possible after an unexpected error) go back to Not run.
        statuses.values().removeIf(s -> s == Status.RUNNING);
        running = false;
        stopRequested = false;
        currentProbe = null;
        notifyChanged();
    }

    /** Counts for the summary line: passed, failed, no result (network or app error), not run (incl. running). */
    int[] counts() {
        int passed = 0, failed = 0, noResult = 0, notRun = 0;
        for (Entry e : entries()) {
            if (e.status.passed) passed++;
            else if (e.status.failed) failed++;
            else if (e.status == Status.NETWORK || e.status == Status.ERROR) noResult++;
            else notRun++;
        }
        return new int[] {passed, failed, noResult, notRun};
    }

    /**
     * Builds the full text report (system info, each entry, summary) and
     * passes it to the callback on the main thread. There is always a report:
     * if no test has run since the app started, system info is gathered now,
     * in the background, and every endpoint is listed as not run.
     */
    void buildReport(Consumer<String> callback) {
        if (lastEnvironment != null) {
            callback.accept(report(lastEnvironment));
            return;
        }
        executor.execute(() -> {
            String environment = environmentReport(new TlsProbe());
            main.post(() -> callback.accept(report(environment)));
        });
    }

    private String report(String environment) {
        StringBuilder sb = new StringBuilder("TLS Check report\n\n");
        sb.append(environment).append('\n');
        for (Entry e : entries()) {
            sb.append("Address: ").append(e.endpoint.address).append('\n');
            sb.append("Expected: ").append(e.endpoint.expectationText()).append('\n');
            sb.append("Status: ").append(e.status.verdict).append('\n');
            if (e.result != null) sb.append(e.result.report);
            sb.append('\n');
        }
        int[] c = counts();
        sb.append("Summary: ").append(c[0]).append(" passed, ").append(c[1]).append(" failed, ")
                .append(c[2]).append(" no result, ").append(c[3]).append(" not run\n");
        return sb.toString();
    }
}
