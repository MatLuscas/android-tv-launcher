package io.github.customhome.launcher.homeassistant;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.ui.Backdrop;
import io.github.customhome.launcher.ui.Fonts;
import io.github.customhome.launcher.ui.GlassDrawable;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * The robot vacuum while it is out of its dock, on a glass card above the now playing card: the robot, what it
 * does ("Robi saugt", "seit 23 min · 12 m²") and two buttons side by side, Pause / Weiter and Station. Up leaves
 * for the top buttons, Down for the now playing card or the dock (see MainActivity).
 */
public final class VacuumCard extends LinearLayout {
    public interface Actions {
        /** Calls vacuum.&lt;service&gt; on the robot. */
        void call(String service);

        void up();

        void down();
    }

    private final float density;
    private final TextView title, info;
    private final LinearLayout left, right;
    private final Actions actions;
    private String leftService, rightService;

    public VacuumCard(Context ctx, Backdrop backdrop, Actions actions) {
        super(ctx);
        this.actions = actions;
        density = ctx.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setPadding(dp(10), dp(11), dp(10), dp(10));
        setBackground(new GlassDrawable(this, backdrop, dp(18), density));
        setVisibility(GONE);
        setAlpha(0f);

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(2), 0, dp(4), 0);
        ImageView robot = new ImageView(ctx);
        robot.setImageResource(R.drawable.ic_vacuum);
        head.addView(robot, new LayoutParams(dp(32), dp(32)));
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(VERTICAL);
        texts.setPadding(dp(8), 0, 0, 0);
        title = Fonts.line(ctx, 15, 500, 0xFFFFFFFF);
        info = Fonts.line(ctx, 12, 400, 0xB8FFFFFF);
        info.setPadding(0, dp(1), 0, 0);
        texts.addView(title);
        texts.addView(info);
        head.addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        addView(head);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        LayoutParams rlp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        addView(row, rlp);
        left = button(ctx, backdrop);
        right = button(ctx, backdrop);
        left.setOnClickListener(v -> actions.call(leftService));
        right.setOnClickListener(v -> actions.call(rightService));
        View.OnKeyListener keys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    actions.up();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    actions.down();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (v == right) left.requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (v == left) right.requestFocus();
                    return true;
                default:
                    return false;
            }
        };
        int gap = dp(6);
        for (LinearLayout b : new LinearLayout[] {left, right}) {
            b.setOnKeyListener(keys);
            LayoutParams lp = new LayoutParams(0, dp(32), 1f);
            if (b == right) lp.leftMargin = gap;
            row.addView(b, lp);
        }
    }

    /** Shows the robot while it is out; false when it is docked (or unknown) and the card should go. */
    public boolean bind(HomeAssistant.Vacuum v) {
        if (v == null || !v.out()) return false;
        // Finding its place on the map at the start counts as cleaning: same buttons, its own words.
        String state = v.needsHelp() ? "error" : v.locating() ? "cleaning" : v.state;
        title.setText(getContext().getString(v.statusText(), v.name));
        title.setTextColor(v.needsHelp() ? 0xF2FFC46B : 0xFFFFFFFF);
        info.setText(infoLine(v));
        info.setVisibility(info.getText().length() == 0 ? GONE : VISIBLE);
        switch (state) {
            case "cleaning":
                set(left, R.drawable.ic_pause, R.string.vac_pause, "pause");
                set(right, R.drawable.ic_house, R.string.vac_dock, "return_to_base");
                break;
            case "returning":
                set(left, R.drawable.ic_stop, R.string.vac_stop, "stop");
                set(right, R.drawable.ic_play, R.string.vac_resume, "start");
                break;
            default:   // paused, standing somewhere, or freed after an error: carry on, or go home
                set(left, R.drawable.ic_play, R.string.vac_resume, "start");
                set(right, R.drawable.ic_house, R.string.vac_dock, "return_to_base");
        }
        return true;
    }

    /** The button Down from the top bar and Up from below land on. */
    public View defaultButton() {
        return left;
    }

    private String infoLine(HomeAssistant.Vacuum v) {
        Context ctx = getContext();
        if (v.needsHelp()) {
            // "Antriebsrad blockiert" from its app, without its own name in front; else what its code means.
            String p = v.problem.replaceFirst("^" + java.util.regex.Pattern.quote(v.name) + ":\\s*", "");
            return !p.isEmpty() ? p : v.error != 0 ? errorText(ctx, v.error) : "";
        }
        StringBuilder b = new StringBuilder();
        boolean working = v.state.equals("cleaning") || v.state.equals("paused") || v.locating();
        // The robot's own clean time when it gives one (pausing doesn't start it over), else since the last change.
        long min = v.minutes >= 0 ? v.minutes : v.since > 0 ? (System.currentTimeMillis() - v.since) / 60_000 : -1;
        if (working && min >= 1) b.append(ctx.getString(R.string.vac_since, (int) min));
        if (working && !Double.isNaN(v.area) && v.area > 0) {
            NumberFormat f = NumberFormat.getNumberInstance(Locale.getDefault());
            f.setMaximumFractionDigits(0);
            b.append(b.length() > 0 ? " · " : "").append(f.format(v.area)).append(" m²");
        }
        if (!working && v.battery >= 0) b.append(ctx.getString(R.string.vac_battery, v.battery));
        return b.toString();
    }

    /** "Steckt fest" for 4012; "Fehler 1234" for a code the list doesn't have. */
    private static String errorText(Context ctx, int code) {
        String text = textFor(code, ctx.getResources().getStringArray(R.array.vac_errors));
        return text.isEmpty() ? ctx.getString(R.string.vac_code, code) : text;
    }

    /** The text of a code in a list of "code|text", empty when it isn't there. */
    static String textFor(int code, String[] list) {
        String key = code + "|";
        for (String entry : list) if (entry.startsWith(key)) return entry.substring(key.length());
        return "";
    }

    private void set(LinearLayout b, int icon, int label, String service) {
        if (b == left) leftService = service;
        else rightService = service;
        ((ImageView) b.getChildAt(0)).setImageResource(icon);
        ((TextView) b.getChildAt(1)).setText(label);
        b.setContentDescription(getContext().getString(label));
    }

    /** A pill button: icon and word together in the middle; white with dark ink while focused. */
    private LinearLayout button(Context ctx, Backdrop backdrop) {
        LinearLayout b = new LinearLayout(ctx);
        b.setOrientation(HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setBackground(GlassDrawable.button(b, backdrop, dp(16), density));
        ColorStateList ink = new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}},
                new int[] {0xFF111111, 0xFFFFFFFF});
        ImageView icon = new ImageView(ctx);
        icon.setDuplicateParentStateEnabled(true);
        icon.setImageTintList(ink);
        LayoutParams ilp = new LayoutParams(dp(14), dp(14));
        ilp.setMarginEnd(dp(6));
        b.addView(icon, ilp);
        TextView t = Fonts.line(ctx, 14, 500, 0xFFFFFFFF);
        t.setDuplicateParentStateEnabled(true);
        t.setTextColor(ink);
        b.addView(t);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * density);
    }
}
