package io.github.customhome.launcher.homeassistant;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.home.TopBarPart;
import io.github.customhome.launcher.menu.Menus;
import io.github.customhome.launcher.ui.Fonts;

/** Home Assistant on the home screen: the pill beside the date and the card it opens. */
public final class HaPill implements TopBarPart {
    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final Handler handler;
    private final float density;
    private final TextView ha;
    private final View haSep;
    private final int haTextColor;
    /** The last look at Home Assistant; null before the first or when it didn't answer. */
    private volatile HomeAssistant.Status haStatus;
    private boolean haLoading;

    public HaPill(HomeScreen home, Menus menus, Handler handler, TextView ha, View haSep) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.handler = handler;
        this.ha = ha;
        this.haSep = haSep;
        haTextColor = ha.getCurrentTextColor();
        density = activity.getResources().getDisplayMetrics().density;
    }

    /** What is known of the house; null before the first look or when it didn't answer. */
    public HomeAssistant.Status status() {
        return haStatus;
    }

    /** Looks at Home Assistant each minute while the home screen shows (one request in the LAN). */
    @Override
    public void refresh() {
        HomeAssistant.Settings s = HomeAssistant.settings(activity);
        if (s == null || (s.alerts.isEmpty() && s.buttons.isEmpty() && s.vacuum == null)) {
            ha.setVisibility(View.GONE);
            haSep.setVisibility(View.GONE);
            haStatus = null;
            home.houseChanged(null);
            return;
        }
        if (haLoading) return;
        haLoading = true;
        Background.run(() -> {
            HomeAssistant.Status status = HomeAssistant.status(activity, s);
            activity.runOnUiThread(() -> {
                haLoading = false;
                haStatus = status;
                showHaSummary(s);
                home.houseChanged(status);
            });
        });
    }

    /**
     * The pill: only what is out of the ordinary ("Balkontür offen  ·  Trockner fertig um 23:40"), in the warning
     * colour; on a normal evening just the house, which still opens the buttons. Hidden when there is nothing to
     * say and no buttons either.
     */
    private void showHaSummary(HomeAssistant.Settings s) {
        HomeAssistant.Status st = haStatus;
        String text = st == null ? activity.getString(R.string.ha_offline) : TextUtils.join("  ·  ", st.alerts);
        if (text.isEmpty() && s.buttons.isEmpty()) {
            ha.setVisibility(View.GONE);
            haSep.setVisibility(View.GONE);
            return;
        }
        boolean alert = st != null && !st.alerts.isEmpty();
        Drawable icon = activity.getDrawable(R.drawable.ic_house).mutate();
        int px = (int) (13 * density);
        icon.setBounds(0, 0, px, px);
        icon.setTint(alert ? 0xF2FFC46B : 0xA6FFFFFF);
        ha.setCompoundDrawablesRelative(icon, null, null, null);
        ha.setCompoundDrawablePadding(text.isEmpty() ? 0 : (int) (5 * density));
        ha.setTextColor(alert ? 0xF2FFC46B : haTextColor);
        ha.setText(text);
        ha.setContentDescription(text.isEmpty() ? activity.getString(R.string.ha_title) : text);
        ha.setVisibility(View.VISIBLE);
        haSep.setVisibility(View.VISIBLE);
    }

    /** OK on the Home Assistant pill: what is out of the ordinary, then the "buttons" to run. */
    public void showCard() {
        HomeAssistant.Settings s = HomeAssistant.settings(activity);
        if (s == null) return;
        HomeAssistant.Status status = haStatus;
        View panel = menus.panel(R.string.ha_title);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, (int) (320 * density));
        if (status == null) menus.addInfoLine(rows, activity.getString(R.string.ha_offline), false);
        else for (String a : status.alerts) {
            menus.addInfoLine(rows, a, true);
            ((TextView) rows.getChildAt(rows.getChildCount() - 1)).setTextColor(0xF2FFC46B);
        }
        if (!s.buttons.isEmpty()) {
            if (rows.getChildCount() > 0) menus.addSeparator(rows);
            for (HomeAssistant.Item it : s.buttons) {
                HomeAssistant.State st = status == null ? null : status.buttons.get(it.entity);
                String title = it.name != null ? it.name : st != null ? st.name : it.entity;
                boolean toggles = !it.entity.startsWith("scene.") && !it.entity.startsWith("script.")
                        && !it.entity.startsWith("automation.") && !it.entity.contains("button.");
                View row = menus.addAction(rows, popup, R.drawable.ic_scene, title, () -> runHa(s, it.entity, title));
                if (toggles && st != null) {
                    TextView value = row.findViewById(R.id.status);
                    value.setText(st.value);
                    Fonts.apply(value, 400);
                    value.setVisibility(View.VISIBLE);
                }
            }
        }
        menus.dropIn(popup, panel, ha, Gravity.START);
        if (!menus.focusFirst(rows)) {
            menus.closeOnAnyKey(panel, popup);
            panel.requestFocus();
        }
    }

    /** Runs a scene, script or toggle, then reads the states again so the pill shows what changed. */
    private void runHa(HomeAssistant.Settings s, String entity, String title) {
        Background.run(() -> {
            boolean ok = HomeAssistant.run(s, entity);
            activity.runOnUiThread(() -> {
                if (!ok) Toast.makeText(activity, activity.getString(R.string.ha_failed, title),
                        Toast.LENGTH_SHORT).show();
                handler.postDelayed(this::refresh, 1500);
            });
        });
    }
}
