package io.github.customhome.launcher.media;

import android.service.notification.NotificationListenerService;

import io.github.customhome.launcher.clock.ClockDream;
import io.github.customhome.launcher.homeassistant.HaNotices;
import io.github.customhome.launcher.homeassistant.MediaScenes;

import java.util.Arrays;
import java.util.List;

/**
 * Exists so the launcher can read media sessions: Android gives that to apps with notification access
 * (granted over adb at install time, cmd notification allow_listener). The system keeps this service
 * bound, so it also runs the PauseWatcher, the Home Assistant scenes for videos (MediaScenes) and notices over
 * them (HaNotices), and restores the screensaver delay after a boot. The launcher never reads or touches notifications.
 */
public class MediaListener extends NotificationListenerService {
    private List<Watcher> watchers;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        // Connected right after boot: the moment to undo Philips' reset of the screensaver delay.
        ClockDream.keepDelay(this);
        if (watchers == null) watchers = Arrays.asList(new PauseWatcher(this), new MediaScenes(this),
                new HaNotices(this));
        for (Watcher w : watchers) w.start();
    }

    @Override
    public void onListenerDisconnected() {
        if (watchers != null) for (Watcher w : watchers) w.stop();
        super.onListenerDisconnected();
    }
}
