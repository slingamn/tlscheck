package network.stronghold.tlscheck;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.TextView;

/** Device, Android version, TLS provider, Conscrypt module and CA store details. */
public class SystemInfoActivity extends Activity {
    private volatile boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_system_info);
        setTitle(R.string.system_info_title);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        TextView info = findViewById(R.id.info);
        // Loading the CA store takes a moment, so do it off the main thread.
        new Thread(() -> {
            String text = new TlsProbe().environmentReport(getApplicationContext());
            runOnUiThread(() -> {
                if (!destroyed) info.setText(text);
            });
        }, "system-info").start();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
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
