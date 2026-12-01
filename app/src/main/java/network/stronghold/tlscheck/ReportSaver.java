package network.stronghold.tlscheck;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import androidx.annotation.RequiresApi;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saves a report as a text file. Android 10+: in Documents/TLS Check/
 * through MediaStore, which needs no storage permission and leaves the file
 * visible in the Files app. Android 7-9: to a file the user picked with the
 * system "Save as" picker (see ReportActions), also without a permission.
 */
final class ReportSaver {
    static final String FOLDER = "TLS Check";

    private ReportSaver() { }

    /** Writes the text and returns the file's name, or throws on failure. Call off the main thread. */
    @RequiresApi(Build.VERSION_CODES.Q)
    static String save(Context context, String text) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName());
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/" + FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("the system refused to create the file");
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("couldn't open the file for writing");
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            return savedName(resolver, uri);
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null); // leave nothing half-written
            throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage(), e);
        }
    }

    /**
     * Android 7-9: writes the text to a document the "Save as" picker
     * created, and returns its name. Call off the main thread.
     */
    static String saveTo(Context context, Uri uri, String text) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        try {
            try (OutputStream out = resolver.openOutputStream(uri, "w")) {
                if (out == null) throw new IOException("couldn't open the file for writing");
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            discard(context, uri); // leave nothing half-written
            throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage(), e);
        }
        return pickedName(resolver, uri);
    }

    /** Deletes a document the picker created, if possible. */
    static void discard(Context context, Uri uri) {
        try {
            DocumentsContract.deleteDocument(context.getContentResolver(), uri);
        } catch (Exception ignored) {
            // nothing more to do
        }
    }

    private static String pickedName(ContentResolver resolver, Uri uri) {
        try (Cursor c = resolver.query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // fall back to the URI
        }
        return uri.getLastPathSegment();
    }

    /** tls-check-<model>-<yyyyMMdd-HHmmss>.txt */
    static String fileName() {
        String model = Build.MODEL == null ? "device" : Build.MODEL.replaceAll("[^A-Za-z0-9-]", "-");
        String time = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        return "tls-check-" + model + "-" + time + ".txt";
    }

    /** MediaStore renames duplicates, so read back the name it actually used. */
    private static String savedName(ContentResolver resolver, Uri uri) {
        try (Cursor c = resolver.query(uri,
                new String[] {MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        }
        return uri.getLastPathSegment();
    }
}
