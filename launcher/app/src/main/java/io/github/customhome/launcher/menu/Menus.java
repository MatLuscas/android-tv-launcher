package io.github.customhome.launcher.menu;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.ui.Backdrop;
import io.github.customhome.launcher.ui.Fonts;
import io.github.customhome.launcher.ui.GlassDrawable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The glass menus and cards that hang under the top bar, and the rows they are made of. One is open at a time; Left
 * and Right go on to the neighbouring menu, Up and Down move between rows, Back closes it.
 */
public final class Menus {
    /** Width of the top-bar menus (Wi-Fi, photo, settings, all apps), so they all look alike. */
    private static final int WIDTH_DP = 270;

    public final FrameLayout root;
    private final HomeScreen home;
    private final Activity activity;
    private final Backdrop backdrop;
    private final float density;
    /** The menu on screen, or null. */
    public GlassMenu open;

    public Menus(HomeScreen home, FrameLayout root, Backdrop backdrop) {
        this.home = home;
        activity = home.activity();
        this.root = root;
        this.backdrop = backdrop;
        density = activity.getResources().getDisplayMetrics().density;
    }

    public int width() {
        return (int) (WIDTH_DP * density);
    }

    public void dismiss() {
        if (open != null) open.dismiss();
    }

    /** An empty menu panel with its title; its rows go into R.id.rows. */
    public View panel(int title) {
        View panel = activity.getLayoutInflater().inflate(R.layout.popup_settings, root, false);
        ((TextView) panel.findViewById(R.id.menuTitle)).setText(title);
        return panel;
    }

    /** An empty card for reading (forecast, waste days), with a darker veil: mostly small text over a bright photo. */
    public LinearLayout card() {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * density);
        panel.setPadding(p, (int) (12 * density), p, (int) (12 * density));
        panel.setBackgroundResource(R.drawable.glass_panel);
        panel.setFocusable(true);
        return panel;
    }

    /** Call after create(): that sets the menus' own veil. */
    public void darken(View panel) {
        if (backdrop.bitmap() != null) panel.setBackground(new GlassDrawable(panel, backdrop, 20 * density, density,
                0xB8000000));
    }

    /** Nothing to press on this card: any key closes it. */
    public void closeOnAnyKey(View panel, GlassMenu menu) {
        panel.setFocusable(true);
        panel.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode != KeyEvent.KEYCODE_BACK) menu.dismiss();
            return keyCode != KeyEvent.KEYCODE_BACK;
        });
    }

    /** Up and Down go from row to row and stop at the ends. Left and Right belong to dispatchKey. */
    public void linkRows(List<View> rows) {
        for (int i = 0; i < rows.size(); i++) {
            final int index = i;
            rows.get(i).setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    int next = index + (keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                    if (next >= 0 && next < rows.size()) rows.get(next).requestFocus();
                    return true;
                }
                return false;
            });
        }
    }

    public void linkRows(LinearLayout rows) {
        List<View> all = new ArrayList<>();
        for (int i = 0; i < rows.getChildCount(); i++) all.add(rows.getChildAt(i));
        linkRows(all);
    }

    /** Puts the focus on the first row that takes it (info lines do not); false when none does. */
    public boolean focusFirst(LinearLayout rows) {
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (rows.getChildAt(i).isFocusable()) {
                rows.getChildAt(i).requestFocus();
                return true;
            }
        }
        return false;
    }

    /** The thin progress bar of the memory box and the speed test, 0 to 1000. */
    ProgressBar thinBar(int color) {
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x40FFFFFF));
        return bar;
    }

    /** The top buttons' icons at 16dp instead of their 22dp intrinsic size. */
    public void smallIcon(TextView button, Drawable d) {
        if (d == null) return;
        int px = Math.round(16 * density);
        d.setBounds(0, 0, px, px);
        button.setCompoundDrawablesRelative(d, null, null, null);
    }

    /** A row with icon and title and nothing else, not yet added. */
    View plainRow(LinearLayout rows, int icon, CharSequence title) {
        View row = inflateRow(rows);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.findViewById(R.id.status).setVisibility(View.GONE);
        return row;
    }

    /** A row that closes the menu and does something when pressed. */
    public View addAction(LinearLayout rows, GlassMenu menu, int icon, CharSequence title, Runnable action) {
        View row = plainRow(rows, icon, title);
        row.setOnClickListener(v -> {
            menu.dismiss();
            action.run();
        });
        rows.addView(row);
        return row;
    }

    /** Left/Right inside an open menu: on to the neighbouring top-bar menu, as the buttons are ordered on screen. */
    public boolean dispatchKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (open == null || (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT)) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) switchMenu(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
        return true;
    }

    public GlassMenu create(View panel, int width) {
        TextView menuTitle = panel.findViewById(R.id.menuTitle);
        if (menuTitle != null) Fonts.apply(menuTitle, 500);
        // Over a photo the menus are glass too, with a darker veil than the buttons so every row reads.
        if (backdrop.bitmap() != null) panel.setBackground(new GlassDrawable(panel, backdrop, 20 * density, density,
                0x80000000));
        if (open != null) open.dismiss();
        GlassMenu menu = new GlassMenu(panel, width);
        open = menu;
        return menu;
    }

    private void switchMenu(int direction) {
        int[] order = {R.id.weather, R.id.waste, R.id.ha, R.id.btnWifi, R.id.btnInputs, R.id.btnPhoto,
                R.id.btnSettings};
        int at = -1;
        for (int i = 0; i < order.length; i++) if (order[i] == open.slot) at = i;
        if (at < 0) return;
        for (int i = at + direction; i >= 0 && i < order.length; i += direction) {
            View next = activity.findViewById(order[i]);
            if (next == null || next.getVisibility() != View.VISIBLE) continue;
            open.dismiss();
            next.requestFocus();
            next.performClick();
            return;
        }
    }

    /** Full-screen layer above everything that holds the open menu; created on first use. */
    private FrameLayout menuLayer;
    /** Focusability of the root's other children while a menu is open, to restore afterwards. */
    private final Map<ViewGroup, Integer> blocked = new HashMap<>();

    /**
     * A menu drawn inside the home screen's own window. A PopupWindow is a window of its own, and creating
     * one costs the TV a noticeable moment on every open; this is only a view being shown. While it is open
     * everything behind it is unfocusable, so the remote stays inside the menu, and Back closes it.
     */
    public final class GlassMenu {
        public final View panel;
        /** The top-bar button this menu belongs to (the weather for the forecast), for Left/Right. */
        int slot;
        private int width;
        private boolean showing;
        private View returnFocus;

        GlassMenu(View panel, int width) {
            this.panel = panel;
            this.width = width;
        }

        void setWidth(int w) {
            width = w;
            if (showing) {
                ViewGroup.LayoutParams lp = panel.getLayoutParams();
                lp.width = w;
                panel.setLayoutParams(lp);
            }
        }

        /** Hangs the menu 10dp under the anchor, left-aligned (START) or right-aligned (END) with it. */
        void showUnder(View anchor, int gravity) {
            returnFocus = activity.getCurrentFocus();
            // The button stays lit while its menu is open, so you can see which menu you are in.
            View button = activity.findViewById(slot);
            if (button != null) button.setSelected(true);
            if (menuLayer == null) {
                menuLayer = new FrameLayout(activity);
                menuLayer.setTranslationZ(100 * density);
                root.addView(menuLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }
            int[] a = new int[2], r = new int[2];
            anchor.getLocationInWindow(a);
            root.getLocationInWindow(r);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = a[1] - r[1] + anchor.getHeight() + (int) (10 * density);
            if (gravity == Gravity.END) {
                lp.gravity = Gravity.TOP | Gravity.END;
                lp.rightMargin = root.getWidth() - (a[0] - r[0] + anchor.getWidth());
            } else {
                lp.gravity = Gravity.TOP | Gravity.START;
                lp.leftMargin = a[0] - r[0];
            }
            for (int i = 0; i < root.getChildCount(); i++) {
                View c = root.getChildAt(i);
                if (c != menuLayer && c instanceof ViewGroup && !blocked.containsKey(c)) {
                    blocked.put((ViewGroup) c, ((ViewGroup) c).getDescendantFocusability());
                    ((ViewGroup) c).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                }
            }
            menuLayer.addView(panel, lp);
            menuLayer.setVisibility(View.VISIBLE);
            showing = true;
        }

        public void dismiss() {
            if (!showing) return;
            showing = false;
            panel.animate().cancel();
            menuLayer.removeView(panel);
            if (menuLayer.getChildCount() == 0) menuLayer.setVisibility(View.GONE);
            for (Map.Entry<ViewGroup, Integer> e
                    : blocked.entrySet()) e.getKey().setDescendantFocusability(e.getValue());
            blocked.clear();
            if (open == this) open = null;
            View button = activity.findViewById(slot);
            if (button != null) button.setSelected(false);
            if (returnFocus != null && returnFocus.isAttachedToWindow()) returnFocus.requestFocus();
        }
    }

    /** Drop in: fade and unfold from the top edge, hanging under the anchor pill. */
    public void dropIn(GlassMenu popup, View panel, View anchor, int gravity) {
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.slot = anchor.getId() == R.id.date ? R.id.weather : anchor.getId();
        popup.showUnder(anchor, gravity);
        // Start the animation when the menu's first frame is about to be drawn, so it is always seen in full.
        panel.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                panel.getViewTreeObserver().removeOnPreDrawListener(this);
                panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(220)
                        .setInterpolator(new DecelerateInterpolator(1.6f)).start();
                return true;
            }
        });
    }

    public void addSeparator(LinearLayout rows) {
        View line = new View(activity);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
    }

    /** A menu row with its title in Outfit 500 from the font cache (see Fonts). */
    View inflateRow(LinearLayout rows) {
        View row = activity.getLayoutInflater().inflate(R.layout.item_input, rows, false);
        Fonts.apply(row.findViewById(R.id.title), 500);
        return row;
    }

    public void addInfoLine(LinearLayout rows, String text, boolean title) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (title) Fonts.body(t);
        else Fonts.detail(t);
        int h = (int) (12 * density);
        t.setPadding(h, (int) ((title ? 4 : 2) * density), h, (int) (2 * density));
        rows.addView(t);
    }

    public TextView heading(String text) {
        TextView t = new TextView(activity);
        t.setText(text);
        Fonts.label(t);
        t.setPadding((int) (4 * density), (int) (6 * density), 0, (int) (4 * density));
        return t;
    }
}
