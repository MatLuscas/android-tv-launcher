package io.github.customhome.launcher.photo;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.home.HomeScreen;
import io.github.customhome.launcher.home.TopBarPart;
import io.github.customhome.launcher.menu.Menus;
import io.github.customhome.launcher.ui.Backdrop;

import java.util.Calendar;
import java.util.Collections;

/** The photo behind the home screen and the menu of its button: next photo, pin it, night mode. */
public final class HomePhoto implements TopBarPart {
    private final HomeScreen home;
    private final Activity activity;
    private final Menus menus;
    private final Handler handler;
    private final Backdrop backdrop;
    /** The day (yyyy-MM-dd) the home photo is for; null until one is shown. */
    private String photoDay;

    public HomePhoto(HomeScreen home, Menus menus, Handler handler, Backdrop backdrop) {
        this.home = home;
        activity = home.activity();
        this.menus = menus;
        this.handler = handler;
        this.backdrop = backdrop;
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences("photo", Context.MODE_PRIVATE);
    }

    /**
     * A photo from the recent photos of the day behind the home screen, a different one every
     * photo_rotate_hours (0: today's, once a day); the glass follows it.
     */
    @Override
    public void refresh() {
        final SharedPreferences prefs = prefs();
        final String pinnedKey = prefs.getString("pinned_key", null);
        final int offset = prefs.getInt("offset", 0);
        Calendar cal = Calendar.getInstance();
        int hours = activity.getResources().getInteger(R.integer.photo_rotate_hours);
        int slotsPerDay = hours <= 0 ? 1 : Math.max(1, 24 / hours);
        final int slot = cal.get(Calendar.DAY_OF_YEAR) * slotsPerDay
                + (hours <= 0 ? 0 : cal.get(Calendar.HOUR_OF_DAY) / hours);
        final boolean night = Night.now(activity);
        String day = (pinnedKey != null ? "pin:" + pinnedKey : cal.get(Calendar.YEAR) + "-" + slot + "+" + offset)
                + (night ? ":night" : "");
        if (day.equals(photoDay)) return;
        photoDay = day;
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        final int w = dm.widthPixels, h = dm.heightPixels;
        Background.run(() -> {
            java.util.List<DailyPhoto.Photo> list;
            if (pinnedKey != null) {
                // The pinned photo, from the cache, even after Bing's lists have moved on.
                list = Collections.singletonList(new DailyPhoto.Photo(prefs.getString("pinned_url", ""),
                        pinnedKey, prefs.getString("pinned_title", ""), prefs.getString("pinned_credit", "")));
            } else {
                list = DailyPhoto.list(activity);
            }
            final int pick = list.isEmpty() || pinnedKey != null ? 0
                    : Math.floorMod((hours <= 0 ? 0 : slot) + offset, list.size());
            Bitmap bmp = list.isEmpty() ? null : DailyPhoto.load(activity, list.get(pick), w);
            if (bmp != null) bakeScrim(bmp, night);
            Bitmap blurred = bmp == null ? null : Backdrop.blur(bmp, w, h);
            handler.post(() -> {
                if (bmp == null) {
                    photoDay = null;   // offline with nothing cached: try again next time Home opens
                    return;
                }
                DailyPhoto.Photo p = list.get(pick);
                currentPhoto = p;
                if (pinAfterLoad) {
                    pinAfterLoad = false;
                    pinPhoto(p);
                }
                ImageView photo = activity.findViewById(R.id.homePhoto);
                if (photo.getAlpha() > 0f) {
                    // Changing photos: a short dip instead of a hard cut.
                    photo.animate().alpha(0f).setDuration(250).withEndAction(() -> {
                        photo.setImageBitmap(bmp);
                        photo.animate().alpha(1f).setDuration(600).start();
                    }).start();
                } else {
                    photo.setImageBitmap(bmp);
                    photo.animate().alpha(1f).setDuration(900).withEndAction(this::dropHiddenLayers).start();
                }
                backdrop.set(blurred, w, h);
                ((TextView) activity.findViewById(R.id.photoTitle)).setText(p.title);
                TextView credit = activity.findViewById(R.id.photoCredit);
                credit.setText(p.credit);
                credit.setVisibility(p.credit.isEmpty() ? View.GONE : View.VISIBLE);
                if (activity.getResources().getBoolean(R.bool.photo_caption)) {
                    activity.findViewById(R.id.photoCaption).animate().alpha(1f).setDuration(900).start();
                }
            });
        });
    }

    /** The photo on screen now, for pinning. */
    private DailyPhoto.Photo currentPhoto;
    /** Set by "Next photo" while a photo is pinned: the next photo becomes the pinned one. */
    private boolean pinAfterLoad;

    private boolean photoPinned() {
        return prefs().getString("pinned_key", null) != null;
    }

    private void pinPhoto(DailyPhoto.Photo p) {
        prefs().edit()
                .putString("pinned_key", p.key).putString("pinned_url", p.url)
                .putString("pinned_title", p.title).putString("pinned_credit", p.credit).apply();
        photoDay = "pin:" + p.key;
    }

    /** The photo button: next photo, and pin or unpin the one on screen. */
    public void showMenu() {
        View anchor = activity.findViewById(R.id.btnPhoto);
        View panel = menus.panel(R.string.photo);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Menus.GlassMenu popup = menus.create(panel, menus.width());
        menus.addAction(rows, popup, R.drawable.ic_landscape, activity.getString(R.string.photo_next), () -> {
            SharedPreferences prefs = prefs();
            boolean pinned = photoPinned();
            prefs.edit().putInt("offset", prefs.getInt("offset", 0) + 1).remove("pinned_key").apply();
            pinAfterLoad = pinned;
            photoDay = null;
            refresh();
        });
        boolean pinned = photoPinned();
        menus.addAction(rows, popup, R.drawable.ic_lock, activity.getString(pinned ? R.string.photo_unpin
                : R.string.photo_pin), () -> {
            if (photoPinned()) {
                prefs().edit().remove("pinned_key").apply();
                photoDay = null;
                refresh();
            } else if (currentPhoto != null) {
                pinPhoto(currentPhoto);
            }
        });
        int[] nightLabels = {R.string.night_auto, R.string.night_on, R.string.night_off};
        menus.addAction(rows, popup, R.drawable.ic_moon, activity.getString(nightLabels[Night.mode(activity)]), () -> {
            Night.nextMode(activity);
            photoDay = null;   // the photo is darkened when it loads: load it again in the new mode
            refresh();
            // Open the menu again, so the new mode shows and one more click switches on.
            handler.postDelayed(() -> {
                showMenu();
                LinearLayout r = menus.open == null ? null : menus.open.panel.findViewById(R.id.rows);
                if (r != null && r.getChildCount() > 2) r.getChildAt(2).requestFocus();
            }, 250);
        });
        menus.linkRows(rows);
        menus.dropIn(popup, panel, anchor, Gravity.END);
        rows.getChildAt(0).requestFocus();
    }

    /**
     * Darkens the top and bottom of the photo so the text reads, drawn into the bitmap once instead of
     * as a full-screen layer the TV's GPU would blend on every frame.
     */
    private static void bakeScrim(Bitmap bmp, boolean night) {
        if (!bmp.isMutable()) return;
        Canvas c = new Canvas(bmp);
        // Night mode: the whole photo a good deal darker and a little warmer, so the screen is calm in a dark room.
        if (night) c.drawColor(0x8C0A0603);
        Paint p = new Paint();
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, bmp.getHeight(),
                new int[] {0x99000000, 0x14000000, 0x29000000, 0xD9000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bmp.getWidth(), bmp.getHeight(), p);
    }

    /**
     * Once the photo covers the screen, nothing under it is ever seen: drop the window and menus.root
     * backgrounds, two full-screen layers the GPU would otherwise fill on every frame.
     */
    private void dropHiddenLayers() {
        activity.getWindow().setBackgroundDrawable(null);
        menus.root.setBackground(null);
    }
}
