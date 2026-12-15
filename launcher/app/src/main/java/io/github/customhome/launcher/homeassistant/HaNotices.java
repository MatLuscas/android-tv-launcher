package io.github.customhome.launcher.homeassistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.home.MainActivity;
import io.github.customhome.launcher.media.Watcher;
import io.github.customhome.launcher.ui.OverlayCard;

import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home Assistant alerts marked "notify" (the dryer is done) as a card over whatever plays, like
 * the waste reminder: once each time one starts to hold. Looks every minute while the screen is on; what already
 * holds when the TV comes on is not news. Runs in the media listener, so it works while another app is on screen.
 * Also switches the bed lamps on when the TV is switched off in the evening (homeassistant.json tv_off): right
 * away, before standby takes the Wi-Fi.
 */
public final class HaNotices implements Watcher {
    private static final String TAG = "TvHome.HANotice";
    private static final long EVERY_MS = 60_000;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    /** The notices that held at the last look; null until a first look after the screen came on. */
    private Set<String> seen;
    /** The settings of that look: alerts that are new because the file changed are not news either. */
    private HomeAssistant.Settings seenWith;
    private boolean running;

    private final Runnable look = this::look;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            handler.removeCallbacks(look);
            seen = null;
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) handler.postDelayed(look, 5000);
            else bedLights();
        }
    };

    public HaNotices(Context ctx) {
        this.ctx = ctx;
    }

    @Override
    public void start() {
        if (running) return;
        running = true;
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        ctx.registerReceiver(screen, f);
        handler.post(look);
    }

    @Override
    public void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(look);
        try {
            ctx.unregisterReceiver(screen);
        } catch (IllegalArgumentException ignored) {
        }
    }

    private void look() {
        handler.removeCallbacks(look);
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (!running || (pm != null && !pm.isInteractive())) return;
        handler.postDelayed(look, EVERY_MS);
        HomeAssistant.Settings s = HomeAssistant.settings(ctx);
        if (s == null || s.alerts.isEmpty()) return;
        net.execute(() -> {
            HomeAssistant.Status st = HomeAssistant.status(ctx, s);
            if (st == null) return;   // offline: keep what was seen, so coming back is not news either
            handler.post(() -> changed(s, st.notices));
        });
    }

    private void bedLights() {
        HomeAssistant.Settings s = HomeAssistant.settings(ctx);
        if (s == null || s.bedLights.isEmpty() || !HaPrefs.on(ctx, HaPrefs.BED)) return;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean evening = s.bedFrom <= s.bedUntil ? hour >= s.bedFrom && hour < s.bedUntil
                : hour >= s.bedFrom || hour < s.bedUntil;   // 20 to 5 runs over midnight
        if (!evening) return;
        net.execute(() -> {
            for (String e : s.bedLights) {
                HomeAssistant.call(s, e.substring(0, Math.max(0, e.indexOf('.'))), "turn_on", e);
            }
        });
    }

    private void changed(HomeAssistant.Settings s, Map<String, String> now) {
        Set<String> before = s == seenWith ? seen : null;
        seen = new HashSet<>(now.keySet());
        seenWith = s;
        if (before == null || !HaPrefs.on(ctx, HaPrefs.NOTIFY) || MainActivity.inFront) return;
        for (Map.Entry<String, String> e : now.entrySet()) {
            if (before.contains(e.getKey())) continue;
            Drawable icon = ctx.getDrawable(R.drawable.ic_house).mutate();
            icon.setTint(0xF2FFC46B);
            OverlayCard.show(ctx, ctx.getString(R.string.ha_title),
                    Collections.singletonList(new OverlayCard.Line(icon, e.getValue())));
        }
    }
}
