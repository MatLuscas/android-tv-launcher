package io.github.customhome.launcher.remote;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Apps;

/**
 * The remote's app buttons, redirected. Philips' key service (org.droidtv.GlobalKey) turns a button such as
 * "Rakuten TV" into an intent like org.droidtv.tv.intent.action.LAUNCH_RAKUTEN_TV; with that app not
 * installed, this activity takes the intent and opens the app config.xml app_key_rakuten names instead.
 * No window of its own: it starts the app and is gone.
 */
public class AppKeyActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String pkg = getString(R.string.app_key_rakuten).trim();
        Intent i = pkg.isEmpty() ? null : Apps.launchIntent(this, pkg);
        if (i != null) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            } catch (Exception ignored) {
            }
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
