package io.github.customhome.launcher.core;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import io.github.customhome.launcher.R;

/** How to start the apps on the TV. */
public final class Apps {
    private Apps() {}

    /** An installed app: its TV entry point, else its phone one; null when it has neither. */
    public static Intent launchIntent(Context ctx, String pkg) {
        Intent i = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : ctx.getPackageManager().getLaunchIntentForPackage(pkg);
    }

    /**
     * The Live TV app opened on a fixed source (config.xml live_tv_uri, Philips: satellite), or null when
     * pkg is not the Live TV app or no URI is set.
     */
    public static Intent liveTvIntent(Context ctx, String pkg) {
        String uri = ctx.getString(R.string.live_tv_uri).trim();
        if (uri.isEmpty() || pkg == null || !pkg.equals(ctx.getString(R.string.live_tv_package))) return null;
        return new Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
