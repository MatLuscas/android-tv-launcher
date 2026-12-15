package io.github.customhome.launcher.clock;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Config;
import io.github.customhome.launcher.core.Net;
import io.github.customhome.launcher.homeassistant.HaPrefs;
import io.github.customhome.launcher.homeassistant.HomeAssistant;
import io.github.customhome.launcher.media.CoverArt;
import io.github.customhome.launcher.media.NowPlaying;
import io.github.customhome.launcher.photo.DailyPhoto;
import io.github.customhome.launcher.photo.Night;
import io.github.customhome.launcher.weather.Weather;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The clock screen behind the screensaver (ClockDream) and the pause screen over a paused video
 * (PauseOverlay): the launcher's thin clock and date on black, over a slow ambient glow.
 * Clock, date and weather sit top left, the photo credit top right, the song playing bottom left.
 * Every minute the clock also shifts a few pixels and the glow changes colour, so nothing burns in.
 * With dream_photos on, Bing's photos of the day replace the glow, a new one every minute with a slow
 * zoom; they are kept in the cache directory, so the screensaver still has photos offline.
 * The weather line uses the home screen's weather settings. Network work runs on one background thread.
 * Under the weather, Home Assistant's alerts and the robot vacuum while it is out (HaPrefs "dream").
 */
public final class ClockScreen {
    private final Context ctx;

    ClockScreen(Context ctx) {
        this.ctx = ctx;
    }

    private static final String TAG = "TvHome.Clock";

    private static final long MOVE_MS = 60_000L;
    private static final long WEATHER_MS = 30 * MOVE_MS;
    /** Deep, low-brightness glow colours; the glow is drawn at partial alpha on black. */
    private static final int[] PALETTE = {0xFF2B5CFF, 0xFF00A39A, 0xFF8A3FFC, 0xFFE0661B, 0xFFD6336C};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** Set once the screen is gone: late network answers must not touch it (a crash here ends the dream and the TV sleeps). */
    private volatile boolean detached;
    private View content;
    private View ambient;
    private GradientDrawable glow;
    private int colorIndex;
    private int glowColor;

    private boolean photosOn;
    private ImageView photoA, photoB;
    private boolean frontIsA;
    private View scrim;
    private TextView caption;
    private final List<DailyPhoto.Photo> photos = new ArrayList<>();
    private int photoIndex = -1;
    private ObjectAnimator zoomA, zoomB;

    private View nowBox;
    private TextView nowSong, nowArtist;
    private NowPlaying nowPlaying;
    private CoverArt nowCover;

    private TextView weather;
    private TextView ha;
    private String weatherUrl, weatherPlace;
    private long weatherAt = -WEATHER_MS;

    /** Photos change half a minute off the clock's move, so two animations never start in the same frame. */
    private final Runnable photoTick = new Runnable() {
        @Override
        public void run() {
            nextPhoto();
            handler.postDelayed(this, MOVE_MS);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            moveClock();
            if (!photosOn || photos.isEmpty()) shiftGlow();   // the glow is hidden behind the photos
            updateWeather();
            updateHa();
            handler.postDelayed(this, MOVE_MS);
        }
    };

    /** Binds to the inflated dream_clock layout. */
    void attach(View root) {
        Config cfg = Config.load(ctx);

        content = root.findViewById(R.id.dreamContent);
        ambient = root.findViewById(R.id.dreamAmbient);
        glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        ambient.setBackground(glow);
        ambient.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                glow.setGradientRadius((r - l) * 0.55f));
        colorIndex = random.nextInt(PALETTE.length);
        setGlow(PALETTE[colorIndex]);

        photosOn = cfg.dreamPhotos;
        photoA = root.findViewById(R.id.dreamPhotoA);
        photoB = root.findViewById(R.id.dreamPhotoB);
        scrim = root.findViewById(R.id.dreamScrim);
        caption = root.findViewById(R.id.dreamCaption);
        // Where the photo was taken: off like on the home screen (config photo_caption).
        if (!ctx.getResources().getBoolean(R.bool.photo_caption)) caption.setVisibility(View.GONE);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x99000000, 0x40000000, 0x40000000, 0xCC000000}));

        nowBox = root.findViewById(R.id.dreamNowPlaying);
        nowCover = new CoverArt(root.findViewById(R.id.dreamArt),
                Math.round(132 * ctx.getResources().getDisplayMetrics().density));
        nowSong = root.findViewById(R.id.dreamSong);
        nowArtist = root.findViewById(R.id.dreamArtist);
        if (cfg.nowPlaying) nowPlaying = new NowPlaying(ctx, handler, this::showNowPlaying);

        weather = root.findViewById(R.id.dreamWeather);
        ha = root.findViewById(R.id.dreamHa);
        weatherPlace = cfg.weatherPlace;
        weatherUrl = Weather.url(cfg, false);
    }

    void start() {
        content.setAlpha(0f);
        content.post(() -> {
            placeClock();
            content.animate().alpha(1f).setDuration(1200).start();
        });
        if (photosOn) loadPhotoList();
        if (nowPlaying != null) nowPlaying.start();
        updateWeather();
        updateHa();
        handler.postDelayed(tick, MOVE_MS);
        if (photosOn) handler.postDelayed(photoTick, MOVE_MS + MOVE_MS / 2);
    }

    void pause() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(photoTick);
    }

    void detach() {
        detached = true;
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        if (nowPlaying != null) nowPlaying.stop();
        if (zoomA != null) zoomA.cancel();
        if (zoomB != null) zoomB.cancel();
        photoA.setImageDrawable(null);
        photoB.setImageDrawable(null);
    }

    /** Background work, skipped once the screen is gone. */
    private void background(Runnable r) {
        if (detached) return;
        try {
            io.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
        }
    }

    /** Back on the main thread, unless the screen is gone by then. */
    private void ui(Runnable r) {
        handler.post(() -> {
            if (!detached) r.run();
        });
    }

    /** A slow shift of a few pixels, so the clock in its corner never burns in. */
    private void moveClock() {
        float[] d = jitter();
        content.animate().translationX(d[0]).translationY(d[1]).setDuration(3000).start();
    }

    /** The clock stays in the top left corner, a few pixels off its spot, with the glow centred behind it. */
    private void placeClock() {
        float[] d = jitter();
        content.setTranslationX(d[0]);
        content.setTranslationY(d[1]);
        View parent = (View) content.getParent();
        if (parent.getWidth() > 0 && parent.getHeight() > 0) {
            glow.setGradientCenter((content.getLeft() + content.getWidth() / 2f) / parent.getWidth(),
                    (content.getTop() + content.getHeight() / 2f) / parent.getHeight());
        }
    }

    /** Up to 6 dp right and down from the corner, never towards the screen edge. */
    private float[] jitter() {
        float j = 6 * ctx.getResources().getDisplayMetrics().density;
        return new float[] {random.nextFloat() * j, random.nextFloat() * j};
    }

    private void shiftGlow() {
        int from = glowColor;
        colorIndex = (colorIndex + 1) % PALETTE.length;
        ValueAnimator anim = ValueAnimator.ofObject(new ArgbEvaluator(), from, PALETTE[colorIndex]);
        anim.setDuration(8000);
        anim.addUpdateListener(a -> setGlow((int) a.getAnimatedValue()));
        anim.start();
    }

    private void setGlow(int color) {
        glowColor = color;
        int c = color & 0x00FFFFFF;
        glow.setColors(new int[]{0x40000000 | c, 0x14000000 | c, 0x00000000 | c});
    }

    // ---- photos ---------------------------------------------------------------------------------

    /** Today's list from Bing, or the last list saved when offline; then the first photo. */
    private void loadPhotoList() {
        background(() -> {
            List<DailyPhoto.Photo> list = DailyPhoto.list(ctx);
            ui(() -> {
                photos.clear();
                photos.addAll(list);
                // A different order every time, so a long evening does not start with the same photos.
                Collections.shuffle(photos, random);
                nextPhoto();
            });
        });
    }

    private void nextPhoto() {
        if (photos.isEmpty()) return;
        photoIndex = (photoIndex + 1) % photos.size();
        final DailyPhoto.Photo p = photos.get(photoIndex);
        final int width = ctx.getResources().getDisplayMetrics().widthPixels;
        background(() -> {
            Bitmap bmp = DailyPhoto.load(ctx, p, width);
            // Upload it to the GPU now, on this thread, instead of in the first frame of the fade.
            if (bmp != null) bmp.prepareToDraw();
            if (bmp != null) ui(() -> showPhoto(bmp, p.caption()));
        });
    }

    /** Fades the new photo in over the old one and starts a slow zoom; the glow steps aside. */
    private void showPhoto(Bitmap bmp, String text) {
        ImageView front = frontIsA ? photoB : photoA;
        ImageView back = frontIsA ? photoA : photoB;
        frontIsA = !frontIsA;
        front.setImageBitmap(bmp);
        front.bringToFront();
        scrim.bringToFront();
        caption.bringToFront();
        content.bringToFront();
        nowBox.bringToFront();
        front.setAlpha(0f);
        front.setScaleX(1f);
        front.setScaleY(1f);
        // Night mode dims the photo itself, not its opacity: half transparent, the new photo let the old one show
        // through until that was dropped at the end of the fade, and the fade seemed to break off.
        if (Night.now(ctx)) front.setColorFilter(0x80000000, android.graphics.PorterDuff.Mode.SRC_ATOP);
        else front.clearColorFilter();
        // Evenly from start to end: the default curve rushes through the middle, and the new photo seemed to pop in.
        front.animate().alpha(1f).setDuration(2500).setInterpolator(new LinearInterpolator()).withEndAction(() -> {
            back.setAlpha(0f);
            back.setImageDrawable(null);
        }).start();
        // The old photo keeps its slow zoom until it has faded out; only the new one starts its own.
        if (front == photoA ? zoomA != null : zoomB != null) (front == photoA ? zoomA : zoomB).cancel();
        ObjectAnimator zoom = ObjectAnimator.ofPropertyValuesHolder(front,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.08f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.08f));
        zoom.setDuration(MOVE_MS + 5000);
        zoom.setInterpolator(new LinearInterpolator());
        zoom.start();
        if (front == photoA) zoomA = zoom;
        else zoomB = zoom;
        scrim.animate().alpha(1f).setDuration(2000).start();
        ambient.animate().alpha(0f).setDuration(2000).start();
        if (caption.getVisibility() != View.VISIBLE) return;   // no text to swap: not even a layout pass mid-fade
        caption.animate().alpha(0f).setDuration(600).withEndAction(() -> {
            caption.setText(text);
            caption.animate().alpha(1f).setDuration(1400).start();
        }).start();
    }

    // ---- now playing ----------------------------------------------------------------------------

    private void showNowPlaying(NowPlaying.Track t) {
        if (t == null || t.resumeOnly) {   // the screensaver shows what plays, not what could go on
            nowBox.setVisibility(View.GONE);
            return;
        }
        nowSong.setText(t.title);
        nowArtist.setText(t.artist);
        nowArtist.setVisibility(t.artist.isEmpty() ? View.GONE : View.VISIBLE);
        nowCover.show(t);
        nowBox.setAlpha(t.playing ? 1f : 0.6f);
        nowBox.setVisibility(View.VISIBLE);
    }

    // ---- weather --------------------------------------------------------------------------------

    private void updateWeather() {
        if (weatherUrl == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now - weatherAt < WEATHER_MS) return;
        weatherAt = now;
        background(() -> {
            String text = null;
            try {
                text = Weather.line(new JSONObject(Net.text(weatherUrl)).getJSONObject("current"), weatherPlace);
            } catch (Exception e) {
                Log.w(TAG, "weather: " + e);
            }
            final String result = text;
            ui(() -> {
                if (result == null) {
                    weatherAt -= WEATHER_MS - 5 * MOVE_MS;   // offline: try again in 5 minutes
                    return;
                }
                weather.setText(result);
                weather.setVisibility(View.VISIBLE);
            });
        });
    }

    // ---- Home Assistant -------------------------------------------------------------------------

    private void updateHa() {
        HomeAssistant.Settings s = HomeAssistant.settings(ctx);
        if (s == null || !HaPrefs.on(ctx, HaPrefs.DREAM)) {
            ha.setVisibility(View.GONE);
            return;
        }
        background(() -> {
            HomeAssistant.Status st = HomeAssistant.status(ctx, s);
            if (st == null) return;   // offline: keep what shows
            List<String> lines = new ArrayList<>(st.alerts);
            HomeAssistant.Vacuum v = st.vacuum;
            if (v != null && v.out() && !v.needsHelp()) {
                lines.add(ctx.getString(v.statusText(), v.name));
            }
            String text = android.text.TextUtils.join("  ·  ", lines);
            ui(() -> {
                if (nowPlaying != null) nowPlaying.setAway(st.musicAway);
                ha.setText(text);
                if (!text.isEmpty()) {
                    Drawable icon = ctx.getDrawable(R.drawable.ic_house).mutate();
                    int px = Math.round(15 * ctx.getResources().getDisplayMetrics().density);
                    icon.setBounds(0, 0, px, px);
                    icon.setTint(0xF2FFC46B);
                    ha.setCompoundDrawablesRelative(icon, null, null, null);
                }
                ha.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }
}
