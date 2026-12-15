package io.github.customhome.launcher.menu;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Apps;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.homeassistant.HaPill;
import io.github.customhome.launcher.homeassistant.HaPrefs;
import io.github.customhome.launcher.homeassistant.HomeAssistant;
import io.github.customhome.launcher.ui.Fonts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The menu under the gear: memory in use, the dock, system settings, every app, and the Home Assistant switches. */
public final class SettingsMenu {
    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final HaPill haPill;
    private final float density;

    public SettingsMenu(HomeScreen home, Menus menus, HaPill haPill) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.haPill = haPill;
        density = activity.getResources().getDisplayMetrics().density;
    }

    private void addRow(LinearLayout rows, Menus.GlassMenu popup, int icon, int title, Runnable action) {
        menus.addAction(rows, popup, icon, activity.getString(title), action);
    }

    /** Settings stays a compact launcher menu so dock editing is available with only the remote. */
    public void show() {
        View anchor = activity.findViewById(R.id.btnSettings);
        View panel = activity.getLayoutInflater().inflate(R.layout.popup_settings, menus.root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, menus.width());

        ((LinearLayout) panel).addView(memoryBox(), 1);
        addRow(rows, popup, R.drawable.ic_edit_dock, R.string.edit_dock, home::showDockEditor);
        addRow(rows, popup, R.drawable.ic_settings, R.string.system_settings,
                () -> home.open(new Intent(Settings.ACTION_SETTINGS)));
        addRow(rows, popup, R.drawable.ic_apps, R.string.all_apps, this::showAllApps);
        if (HomeAssistant.settings(activity) != null) addRow(rows, popup, R.drawable.ic_house, R.string.ha_title,
                this::showHaSettings);

        menus.linkRows(rows);
        menus.dropIn(popup, panel, anchor, Gravity.END);
        if (rows.getChildCount() > 0) rows.getChildAt(0).requestFocus();
    }

    /** "Arbeitsspeicher 1,3 von 2,0 GB belegt" with a bar; amber when nearly full (apps then get closed). */
    private View memoryBox() {
        android.app.ActivityManager am = (android.app.ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double gb = 1024.0 * 1024 * 1024;
        double total = mi.totalMem / gb, used = (mi.totalMem - mi.availMem) / gb, free = mi.availMem / gb;
        float share = mi.totalMem > 0 ? (float) (mi.totalMem - mi.availMem) / mi.totalMem : 0f;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int h = (int) (12 * density);
        box.setPadding(h, (int) (2 * density), h, (int) (10 * density));
        TextView big = new TextView(activity);
        Fonts.body(big);
        big.setText(activity.getString(R.string.memory_used, String.format(Locale.GERMANY, "%.1f", used),
                String.format(Locale.GERMANY, "%.1f", total)));
        box.addView(big);
        ProgressBar bar = menus.thinBar(share >= 0.85f ? 0xFFFFC46B : 0xFFFFFFFF);
        bar.setProgress(Math.round(share * 1000));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (4 * density));
        blp.topMargin = (int) (6 * density);
        box.addView(bar, blp);
        TextView small = new TextView(activity);
        Fonts.detail(small);
        small.setPadding(0, (int) (6 * density), 0, 0);
        small.setText(activity.getString(R.string.memory_free, String.format(Locale.GERMANY, "%.1f", free)));
        box.addView(small);
        return box;
    }

    /** Settings → Zuhause: a switch for each Home Assistant automation the file sets up (HaPrefs), in groups. */
    private void showHaSettings() {
        HomeAssistant.Settings s = HomeAssistant.settings(activity);
        if (s == null) return;
        View panel = menus.panel(R.string.ha_title);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, (int) (360 * density));
        List<View> switches = new ArrayList<>();
        if (s.media()) {
            addHaHeading(rows, R.string.ha_set_watching);
            if (!s.onPlay.isEmpty()) switches.add(addHaSwitch(rows, HaPrefs.FILM, R.drawable.ic_movie,
                    activity.getString(R.string.ha_set_film)));
            if (!s.onPause.isEmpty()) switches.add(addHaSwitch(rows, HaPrefs.PAUSE, R.drawable.ic_pause,
                    activity.getString(R.string.ha_set_pause)));
            switches.add(addHaSwitch(rows, HaPrefs.DARK, R.drawable.ic_moon, activity.getString(R.string.ha_set_dark)));
        }
        if (!s.bedLights.isEmpty()) {
            addHaHeading(rows, R.string.ha_set_after);
            switches.add(addHaSwitch(rows, HaPrefs.BED, R.drawable.ic_bed, activity.getString(R.string.ha_set_bed,
                    s.bedFrom)));
        }
        addHaHeading(rows, R.string.ha_set_notices);
        switches.add(addHaSwitch(rows, HaPrefs.NOTIFY, R.drawable.ic_bell, activity.getString(R.string.ha_set_notify)));
        switches.add(addHaSwitch(rows, HaPrefs.DREAM, R.drawable.ic_clock, activity.getString(R.string.ha_set_dream)));
        // Up and Down go from switch to switch, past the headings.
        menus.linkRows(switches);
        menus.dropIn(popup, panel, activity.findViewById(R.id.btnSettings), Gravity.END);
        switches.get(0).requestFocus();
    }

    /** A group's name over its switches ("BEIM FERNSEHEN"), in the menus' label style. */
    private void addHaHeading(LinearLayout rows, int text) {
        TextView t = new TextView(activity);
        t.setText(text);
        Fonts.label(t);
        int h = (int) (12 * density);
        t.setPadding(h, (int) ((rows.getChildCount() == 0 ? 2 : 14) * density), h, (int) (4 * density));
        rows.addView(t);
    }

    /** One switch row: OK turns it on or off, the ring at the end shows which (as AirPlay's). */
    private View addHaSwitch(LinearLayout rows, String key, int icon, String title) {
        View row = menus.plainRow(rows, icon, title);
        TextView t = row.findViewById(R.id.title);
        Runnable bind = () -> {
            boolean on = HaPrefs.on(activity, key);
            t.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, on ? R.drawable.ic_toggle_on
                    : R.drawable.ic_toggle_off, 0);
            row.setContentDescription(t.getText() + ", " + activity.getString(on ? R.string.ha_on : R.string.ha_off));
        };
        bind.run();
        row.setOnClickListener(v -> {
            HaPrefs.set(activity, key, !HaPrefs.on(activity, key));
            bind.run();
            if (key.equals(HaPrefs.DREAM) || key.equals(HaPrefs.NOTIFY)) haPill.refresh();
        });
        rows.addView(row);
        return row;
    }

    /** Every launchable app, hidden ones included, A to Z, in a scrolling glass list under Settings. */
    private void showAllApps() {
        PackageManager pm = activity.getPackageManager();
        Map<String, CharSequence> apps = new HashMap<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (android.content.pm.ResolveInfo ri
                    : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = ri.activityInfo.packageName;
                // Phone-style launcher entries of system packages are setup wizards and test menus
                // (org.droidtv.devicesetup, settings.SetupMenu...), not apps: only TV apps for those.
                boolean system = (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (cat.equals(Intent.CATEGORY_LAUNCHER) && system) continue;
                if (!pkg.equals(activity.getPackageName()) && !apps.containsKey(pkg)) apps.put(pkg, ri.loadLabel(pm));
            }
        }
        List<String> pkgs = new ArrayList<>(apps.keySet());
        Collections.sort(pkgs, (a, b) -> String.valueOf(apps.get(a)).compareToIgnoreCase(String.valueOf(apps.get(b))));

        View anchor = activity.findViewById(R.id.btnSettings);
        View panel = menus.panel(R.string.all_apps);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, menus.width());
        for (String pkg : pkgs) {
            View row = menus.plainRow(rows, R.drawable.ic_apps, apps.get(pkg));
            ImageView icon = row.findViewById(R.id.icon);
            icon.setImageTintList(null);   // the app's own colours, not the menu's white
            try {
                icon.setImageDrawable(pm.getApplicationIcon(pkg));
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            row.setOnClickListener(v -> {
                popup.dismiss();
                Intent i = Apps.launchIntent(activity, pkg);
                if (i != null) home.open(i);
            });
            rows.addView(row);
        }
        // Too many apps for the screen: scroll inside the panel. Focus moving down scrolls it along.
        ViewGroup parent = (ViewGroup) rows.getParent();
        int index = parent.indexOfChild(rows);
        parent.removeView(rows);
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        parent.addView(scroll, index, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min((int) (dm.heightPixels * 0.72f), (int) (rows.getChildCount() * 42 * density + 12 * density))));
        menus.dropIn(popup, panel, anchor, Gravity.END);
        if (rows.getChildCount() > 0) rows.getChildAt(0).requestFocus();
    }
}
