package network.stronghold.tlscheck;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

/** Small dialogs and checks shared by the main, details and editor screens. */
final class EndpointDialogs {
    private EndpointDialogs() { }

    /** Returns true if no test is running; otherwise tells the user to wait. */
    static boolean checkNotRunning(Activity activity, TestRunner runner) {
        if (runner.isRunning()) {
            Toast.makeText(activity, R.string.wait_for_run, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    /** Asks for confirmation, deletes the endpoint, then calls onDeleted. */
    static void confirmDelete(Activity activity, TestRunner runner, Endpoint endpoint,
            Runnable onDeleted) {
        new AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.delete_confirm, endpoint.address))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    if (!checkNotRunning(activity, runner)) return;
                    runner.delete(endpoint.id);
                    onDeleted.run();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
