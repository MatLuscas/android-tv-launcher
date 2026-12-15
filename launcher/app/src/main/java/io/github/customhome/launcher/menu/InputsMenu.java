package io.github.customhome.launcher.menu;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Apps;
import io.github.customhome.launcher.core.Config;
import io.github.customhome.launcher.home.HomeScreen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The Inputs button and its menu: HDMI ports (with connection state), AV and Live TV. */
public final class InputsMenu {
    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final float density;
    private final View btnInputs;
    private final String liveTvPkg;

    public InputsMenu(HomeScreen home, Menus menus, View btnInputs, Config cfg) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.btnInputs = btnInputs;
        liveTvPkg = cfg.liveTvPackage;
        density = activity.getResources().getDisplayMetrics().density;
    }

    /** This TV reports "standby" for every port whether or not something is plugged in: only definite states show. */
    private void showState(View row, int state) {
        TextView status = row.findViewById(R.id.status);
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            status.setVisibility(View.VISIBLE);
            row.findViewById(R.id.dot).setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            status.setVisibility(View.VISIBLE);
        }
    }

    /** Hides the Inputs pill when it would have nothing to list: streaming boxes have no HDMI-in, AV or tuner. */
    public void updateButton() {
        boolean any = liveTvIntent() != null;
        TvInputManager tim = (TvInputManager) activity.getSystemService(Context.TV_INPUT_SERVICE);
        if (!any && tim != null) {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.isPassthroughInput()) {
                    any = true;
                    break;
                }
            }
        }
        btnInputs.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** The Live TV app's launch intent, on its fixed source when one is set. */
    private Intent liveTvIntent() {
        if (liveTvPkg.isEmpty()) return null;
        Intent onSource = Apps.liveTvIntent(activity, liveTvPkg);
        return onSource != null ? onSource : activity.getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
    }

    /** Switches to a passthrough input (HDMI, AV): ACTION_VIEW on its channel URI, which the Live TV app handles. */
    private void openInput(String inputId) {
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(view);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** Dropdown menu under the Inputs pill: HDMI ports (with connection state), AV and Live TV. */
    public void show() {
        View anchor = activity.findViewById(R.id.btnInputs);
        View panel = activity.getLayoutInflater().inflate(R.layout.popup_inputs, menus.root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);

        // Compact: as wide as the Inputs pill (a touch wider so "HDMI 1" fits), hanging right below it.
        int width = Math.max(anchor.getWidth(), (int) (150 * density));
        final Menus.GlassMenu popup = menus.create(panel, width);

        TvInputManager tim = (TvInputManager) activity.getSystemService(Context.TV_INPUT_SERVICE);
        boolean sawNonHdmi = false;
        String tunerId = null;
        boolean tunerIsHw = false;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(activity)).compareToIgnoreCase(String.valueOf(b.loadLabel(activity)));
            });
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    // Prefer a hardware tuner: the framework names those ".../HW<n>". System apps such as
                    // AirPlay also register software inputs of type TUNER and may sort first.
                    boolean hw = info.getId().matches(".*/HW\\d+$");
                    if (tunerId == null || (hw && !tunerIsHw) || (hw == tunerIsHw
                            && info.getId().compareTo(tunerId) < 0)) {
                        tunerId = info.getId();
                        tunerIsHw = hw;
                    }
                }
                if (!info.isPassthroughInput()) continue;
                CharSequence l = info.loadLabel(activity);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase(Locale.ROOT).contains("HDMI")) label = "HDMI " + label;
                final String id = info.getId();
                int state = tim.getInputState(id);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) menus.addSeparator(rows);
                if (!hdmi) sawNonHdmi = true;
                View row = menus.addAction(rows, popup, hdmi ? R.drawable.ic_input : R.drawable.ic_av, label,
                        () -> openInput(id));
                showState(row, state);
            }
        }
        Intent liveTv = liveTvIntent();
        if (liveTv != null && tunerId != null && activity.getString(R.string.live_tv_uri).isEmpty()) {
            liveTv = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(TvContract.buildChannelUriForPassthroughInput(tunerId),
                            "vnd.android.cursor.item/channel")
                    .setPackage(liveTvPkg);
        }
        if (liveTv != null) {
            if (rows.getChildCount() > 0) menus.addSeparator(rows);
            final Intent liveTvIntent = liveTv;
            menus.addAction(rows, popup, R.drawable.ic_livetv, activity.getString(R.string.live_tv),
                    () -> home.open(liveTvIntent));
        }
        if (rows.getChildCount() == 0) {
            Toast.makeText(activity, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            return;
        }

        // Fit the widest row: a status on a port would otherwise squeeze the names out.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max(width, panel.getMeasuredWidth()));

        menus.dropIn(popup, panel, anchor, Gravity.END);
        rows.getChildAt(0).requestFocus();
    }
}
