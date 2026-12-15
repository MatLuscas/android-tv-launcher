package io.github.customhome.launcher.remote;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Maps the remote's Input button to the system input switcher, from any app. Remotes such as the Chromecast voice
 * remote send KEYCODE_TV for it; on Google TV the stock launcher handles that key, so with the stock launcher
 * disabled the button does nothing. Only KEYCODE_TV is consumed; every other key passes through untouched.
 * It also notes when any key was last pressed (lastKeyAt), so the pause screen knows the TV is idle while
 * music plays in an app that keeps the screen on, and when a seeking key (left, right, fast forward, rewind) was
 * last pressed (lastSeekAt), so the Home Assistant pause light leaves out the pause a player makes while seeking.
 * Key contents are not stored; nothing else is read.
 * Opt-in: INPUT_KEY_SERVICE=1 build-and-install.sh (or -InputKeyService on Windows) enables it.
 */
public class InputKeyService extends AccessibilityService {
    /** elapsedRealtime of the last key press, while the service is connected; 0 when it is not running. */
    public static volatile long lastKeyAt;
    /** elapsedRealtime of the last left, right, fast forward or rewind press; 0 before one. */
    public static volatile long lastSeekAt;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        lastKeyAt = SystemClock.elapsedRealtime();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        lastKeyAt = 0;
        return super.onUnbind(intent);
    }

    private static final String ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS";

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        lastKeyAt = SystemClock.elapsedRealtime();
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD: case KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD:
                lastSeekAt = lastKeyAt;
                break;
            default:
                break;
        }
        if (event.getKeyCode() != KeyEvent.KEYCODE_TV) return false;
        if (event.getAction() == KeyEvent.ACTION_UP) {
            try {
                startActivity(new Intent(ACTION_VIEW_INPUTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException ignored) {
            }
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
