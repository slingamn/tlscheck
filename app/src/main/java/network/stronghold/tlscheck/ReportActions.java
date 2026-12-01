package network.stronghold.tlscheck;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Share and Save for a report's text, used by the main and report screens. */
final class ReportActions {
    private ReportActions() { }

    static void share(Activity activity, String text) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "TLS Check report");
        send.putExtra(Intent.EXTRA_TEXT, text);
        activity.startActivity(Intent.createChooser(send,
                activity.getString(R.string.share_chooser)));
    }

    /** Saves to Documents/TLS Check/ in the background, then shows a toast. */
    static void save(Context context, String text) {
        Context app = context.getApplicationContext();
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
}
