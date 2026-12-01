package network.stronghold.tlscheck;

import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;

/** Shows a Status as an icon (or a spinner while running), with a spoken description. */
final class StatusViews {
    private StatusViews() { }

    static int iconFor(Status status) {
        switch (status) {
            case NETWORK: return R.drawable.ic_status_network;
            case ERROR: return R.drawable.ic_status_error;
            case PASS_CONNECTED: return R.drawable.ic_status_pass_connected;
            case PASS_REJECTED:
            case PASS_TLS_VERSION: return R.drawable.ic_status_pass_rejected;
            case FAIL_REJECTED:
            case FAIL_TLS_VERSION: return R.drawable.ic_status_fail_rejected;
            case FAIL_CONNECTED: return R.drawable.ic_status_fail_connected;
            case NOT_RUN:
            case RUNNING:
            default: return R.drawable.ic_status_not_run;
        }
    }

    static void bind(Status status, ImageView icon, ProgressBar progress) {
        boolean running = status == Status.RUNNING;
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
        icon.setVisibility(running ? View.INVISIBLE : View.VISIBLE);
        icon.setImageResource(iconFor(status));
        ((View) icon.getParent()).setContentDescription(status.verdict);
    }
}
