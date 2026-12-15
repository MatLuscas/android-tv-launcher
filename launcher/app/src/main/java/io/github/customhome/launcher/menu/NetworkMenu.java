package io.github.customhome.launcher.menu;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.core.Net;
import io.github.customhome.launcher.core.Transport;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.home.TopBarPart;
import io.github.customhome.launcher.ui.Fonts;

/** The Wi-Fi button and its menu: the connection in numbers, a speed test, AirPlay on or off, the Wi-Fi settings. */
public final class NetworkMenu implements TopBarPart {
    private static final String AIRPLAY_PKG = "io.github.jqssun.airplay";
    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final Handler handler;
    private final float density;
    private final TextView btnWifi;

    public NetworkMenu(HomeScreen home, Menus menus, Handler handler, TextView btnWifi) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.handler = handler;
        this.btnWifi = btnWifi;
        density = activity.getResources().getDisplayMetrics().density;
    }

    /** The button shows an icon for how the TV is connected; the network's name goes to the content description. */
    @Override
    public void refresh() {
        String text = activity.getString(R.string.wifi);
        int icon = R.drawable.ic_wifi;
        try {
            ConnectivityManager cm = (ConnectivityManager) activity.getSystemService(Context.CONNECTIVITY_SERVICE);
            boolean online = false, ethernet = false, wifi = false;
            // All networks, not just the active one: with a VPN up the active network is the VPN itself.
            for (Network net : cm != null ? cm.getAllNetworks() : new Network[0]) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                online = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ethernet = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true;
            }
            if (!online) {
                text = activity.getString(R.string.offline);
            } else if (ethernet) {
                text = activity.getString(R.string.ethernet);
                icon = R.drawable.ic_ethernet;
            } else if (wifi) {
                WifiManager wm = (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                String ssid = info != null ? info.getSSID() : null;
                if (ssid != null) {
                    ssid = ssid.replace("\"", "").trim();
                    if (!ssid.isEmpty() && !ssid.contains("unknown") && !ssid.equals("0x")) text = ssid;
                }
            }
        } catch (Exception ignored) {
        }
        btnWifi.setContentDescription(text);
        menus.smallIcon(btnWifi, activity.getDrawable(icon));
    }

    /** The Wi-Fi pill: network name, signal, speed, band and address, AirPlay on/off and the Wi-Fi settings. */
    public void show() {
        View anchor = btnWifi;
        View panel = menus.panel(R.string.network);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, menus.width());

        String ssid = null, band = null, ip = null;
        int rssi = Integer.MIN_VALUE, speed = -1;
        try {
            WifiManager wm = (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
            if (info != null && info.getNetworkId() != -1) {
                ssid = info.getSSID() == null ? null : info.getSSID().replace("\"", "").trim();
                rssi = info.getRssi();
                speed = info.getLinkSpeed();
                int f = info.getFrequency();
                band = f >= 5900 ? "6 GHz" : f >= 4900 ? "5 GHz" : f > 0 ? "2,4 GHz" : null;
            }
            ConnectivityManager cm = (ConnectivityManager) activity.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.LinkProperties lp = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
            if (lp != null) {
                for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                    if (la.getAddress() instanceof java.net.Inet4Address) ip = la.getAddress().getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        // The button's text knows the cable too.
        if (ssid == null || ssid.isEmpty() || ssid.contains("unknown")) ssid = btnWifi.getContentDescription().toString();
        menus.addInfoLine(rows, ssid, true);
        if (rssi != Integer.MIN_VALUE) {
            int level = WifiManager.calculateSignalLevel(rssi, 5);
            String[] words = activity.getResources().getStringArray(R.array.signal_words);
            menus.addInfoLine(rows, activity.getString(R.string.signal_line, words[Math.max(0, Math.min(level,
                    words.length - 1))], rssi), false);
        }
        if (speed > 0) menus.addInfoLine(rows, activity.getString(R.string.speed_line, speed) + (band == null ? ""
                : "  ·  " + band), false);
        if (ip != null) menus.addInfoLine(rows, "IP  " + ip, false);
        menus.addSeparator(rows);
        boolean airplay = false;
        try {
            activity.getPackageManager().getPackageInfo(AIRPLAY_PKG, 0);
            airplay = true;
        } catch (Exception ignored) {
        }
        if (airplay) {
            final View row = menus.addAction(rows, popup, R.drawable.ic_airplay, activity.getString(R.string.airplay),
                    () -> {});
            airplayStatus("REMOTE_STATUS", running -> bindAirplayRow(row, popup, running));
        }
        addSpeedTestRow(rows);
        menus.addAction(rows, popup, R.drawable.ic_wifi, activity.getString(R.string.wifi_settings),
                () -> home.open(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        menus.dropIn(popup, panel, anchor, Gravity.END);
        menus.focusFirst(rows);
    }

    /** Last measured internet speed ("70 Mbit/s", "Download · Ping 52 ms"), shown again when the card reopens. */
    private String lastSpeed, lastSpeedDetail;
    private boolean speedTestRunning;
    /** Bytes received so far by the running speed test, for its progress bar. */
    private volatile long speedBytes;
    private static final String SPEED_URL = "https://speed.cloudflare.com/__down?bytes=";
    private static final long SPEED_MAX_BYTES = 50_000_000L, SPEED_MAX_MS = 6000;

    /**
     * "Measure speed": downloads from Cloudflare's public speed test (speed.cloudflare.com) for at most
     * 6 seconds or 50 MB, counting the bytes and throwing them away, and shows the real download rate and the
     * latency under the row with a progress bar meanwhile. Only runs when pressed; the menu stays open.
     */
    private void addSpeedTestRow(LinearLayout rows) {
        View row = menus.plainRow(rows, R.drawable.ic_speed, activity.getString(R.string.speed_test));
        rows.addView(row);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int h = (int) (12 * density);
        box.setPadding(h, (int) (4 * density), h, (int) (8 * density));
        ProgressBar bar = menus.thinBar(0xFFFFFFFF);
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (4 * density)));
        TextView big = new TextView(activity);
        Fonts.body(big);
        big.setPadding(0, (int) (6 * density), 0, 0);
        box.addView(big);
        TextView small = new TextView(activity);
        Fonts.detail(small);
        box.addView(small);
        rows.addView(box);
        boolean shown = lastSpeed != null || speedTestRunning;
        box.setVisibility(shown ? View.VISIBLE : View.GONE);
        bar.setVisibility(speedTestRunning ? View.VISIBLE : View.GONE);
        if (lastSpeed != null && !speedTestRunning) {
            big.setText(lastSpeed);
            small.setText(lastSpeedDetail);
        }

        row.setOnClickListener(v -> {
            if (speedTestRunning) return;
            speedTestRunning = true;
            speedBytes = 0;
            box.setVisibility(View.VISIBLE);
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(0);
            big.setText(R.string.speed_testing);
            small.setText("");
            final long start = SystemClock.elapsedRealtime();
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    if (!speedTestRunning) return;
                    float byTime = (SystemClock.elapsedRealtime() - start) / (float) (SPEED_MAX_MS + 1500);
                    float byBytes = speedBytes / (float) SPEED_MAX_BYTES;
                    bar.setProgress((int) (1000 * Math.min(1f, Math.max(byTime, byBytes))));
                    handler.postDelayed(this, 100);
                }
            };
            handler.post(tick);
            Background.run(() -> {
                String result, detail;
                try {
                    // Latency: time to the first byte of an empty answer, best of three (the connection is reused).
                    long best = Long.MAX_VALUE;
                    for (int i = 0; i < 3; i++) {
                        long t = SystemClock.elapsedRealtime();
                        Net.readAll(Net.open(new Transport.Request("GET", SPEED_URL + 0)));
                        best = Math.min(best, SystemClock.elapsedRealtime() - t);
                    }
                    long bytes = 0, t0 = SystemClock.elapsedRealtime(), now = t0;
                    try (java.io.InputStream in = Net.open(new Transport.Request("GET", SPEED_URL + SPEED_MAX_BYTES))) {
                        byte[] buf = new byte[64 * 1024];
                        for (int n; (n = in.read(buf)) > 0; ) {
                            bytes += n;
                            speedBytes = bytes;
                            now = SystemClock.elapsedRealtime();
                            if (now - t0 >= SPEED_MAX_MS) break;
                        }
                    }
                    double mbit = bytes * 8 / 1e6 / Math.max(0.001, (now - t0) / 1000.0);
                    result = activity.getString(R.string.speed_mbit, Math.round(mbit));
                    detail = activity.getString(R.string.speed_detail, best);
                } catch (Exception e) {
                    result = activity.getString(R.string.speed_failed);
                    detail = "";
                }
                final String r = result, d = detail;
                handler.post(() -> {
                    speedTestRunning = false;
                    lastSpeed = r;
                    lastSpeedDetail = d;
                    if (!box.isAttachedToWindow()) return;
                    bar.setProgress(1000);
                    bar.setVisibility(View.GONE);
                    big.setText(r);
                    small.setText(d);
                });
            });
        });
    }

    private void bindAirplayRow(View row, Menus.GlassMenu popup, boolean running) {
        // "AirPlay" with an empty ring (off) or a green check (on) at the end of the row.
        TextView title = row.findViewById(R.id.title);
        title.setText(R.string.airplay);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, running ? R.drawable.ic_toggle_on
                : R.drawable.ic_toggle_off, 0);
        title.setContentDescription(activity.getString(R.string.airplay) + ", " + activity.getString(running
                ? R.string.airplay_running : R.string.airplay_stopped));
        row.setOnClickListener(v -> {
            popup.dismiss();
            airplayStatus(running ? "REMOTE_STOP" : "REMOTE_START", now -> {
                if (!running) Toast.makeText(activity, activity.getString(R.string.airplay_ready),
                        Toast.LENGTH_LONG).show();
            });
        });
    }

    /** Sends start, stop or status to the AirPlay receiver (RemoteReceiver) and reports whether it runs. */
    private void airplayStatus(String action, java.util.function.Consumer<Boolean> done) {
        // Include stopped packages: after a force stop (or a fresh install) Android delivers nothing otherwise.
        Intent i = new Intent("io.github.jqssun.airplay." + action).setPackage(AIRPLAY_PKG)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        try {
            activity.sendOrderedBroadcast(i, null, new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    done.accept("running".equals(getResultData()));
                }
            }, handler, 0, null, null);
        } catch (Exception e) {
            done.accept(false);
        }
    }
}
