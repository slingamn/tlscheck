package network.stronghold.tlscheck;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.Callable;

/** Share and Save for a report's text, used by the main and report screens. */
final class ReportActions {
    /** Request code for the Android 7-9 "Save as" picker; activities forward it to onActivityResult. */
    static final int REQUEST_SAVE = 0x7e57;

    /** The text waiting for the "Save as" picker to return. Main thread only. */
    private static String pendingText;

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

    /**
     * Android 10+: saves to Documents/TLS Check/ in the background, then
     * shows a toast. Android 7-9: writing there would need the storage
     * permission, so the system "Save as" picker asks where to save instead
     * (no permission needed); the result comes back through onActivityResult.
     */
    static void save(Activity activity, String text) {
        Context app = activity.getApplicationContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            inBackground(app, () -> app.getString(R.string.report_saved,
                    ReportSaver.save(app, text)));
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Intent pick = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, ReportSaver.fileName());
        try {
            pendingText = text;
            activity.startActivityForResult(pick, REQUEST_SAVE);
        } catch (ActivityNotFoundException e) {
            pendingText = null;
            toast(app, app.getString(R.string.report_save_failed, "no file picker on this device"));
        }
    }

    /** Call from Activity.onActivityResult; ignores other request codes. */
    static void onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_SAVE) return;
        String text = pendingText;
        pendingText = null;
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null) return; // cancelled
        Context app = activity.getApplicationContext();
        if (text == null) {
            // The app was restarted while the picker was open.
            ReportSaver.discard(app, uri);
            toast(app, app.getString(R.string.report_save_failed, "the report was lost; save it again"));
            return;
        }
        inBackground(app, () -> app.getString(R.string.report_saved_as,
                ReportSaver.saveTo(app, uri, text)));
    }

    /** Runs the save off the main thread, then toasts its message or the error. */
    private static void inBackground(Context app, Callable<String> save) {
        new Thread(() -> {
            String message;
            try {
                message = save.call();
            } catch (Exception e) {
                message = app.getString(R.string.report_save_failed, e.getMessage());
            }
            String m = message;
            new Handler(Looper.getMainLooper()).post(() -> toast(app, m));
        }, "save-report").start();
    }

    private static void toast(Context app, String message) {
        Toast.makeText(app, message, Toast.LENGTH_LONG).show();
    }
}
