package io.github.customhome.launcher.home;

import android.app.Activity;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.core.Background;
import io.github.customhome.launcher.core.Config;
import io.github.customhome.launcher.homeassistant.HaPill;
import io.github.customhome.launcher.homeassistant.HomeAssistant;
import io.github.customhome.launcher.homeassistant.VacuumCard;
import io.github.customhome.launcher.media.NowPlaying;
import io.github.customhome.launcher.media.NowPlayingCard;
import io.github.customhome.launcher.ui.Backdrop;

/**
 * The cards above the dock while there is something to tell: what plays (NowPlayingCard) and, on top of it, the
 * robot vacuum while it is out (VacuumCard). They step aside while focus is down in the grid rows.
 */
final class DockCards {
    /** Where focus goes when it leaves the cards. */
    interface Exits {
        void toTopBar();

        void toDock();
    }

    private final Activity activity;
    private final FrameLayout root;
    private final View grid;
    private final Handler handler;
    private final HaPill haPill;
    private final float density;
    private final Exits exits;
    /** Null when now_playing is off. */
    private NowPlayingCard nowCard;
    private NowPlaying nowPlaying;
    private VacuumCard vacCard;
    /** False while focus is in the grid rows below the dock, where the card would cover tiles. */
    private boolean cardAllowed = true;

    DockCards(Activity activity, FrameLayout root, View grid, Backdrop backdrop, Handler handler, Config cfg,
            HaPill haPill,
              Exits exits) {
        this.activity = activity;
        this.root = root;
        this.grid = grid;
        this.handler = handler;
        this.haPill = haPill;
        this.exits = exits;
        density = activity.getResources().getDisplayMetrics().density;
        if (cfg.nowPlaying) {
            nowCard = new NowPlayingCard(activity, backdrop, handler,
                    new NowPlayingCard.Exits() {
                        @Override
                        public void up() {
                            if (vacShowing()) vacCard.defaultButton().requestFocus();
                            else exits.toTopBar();
                        }

                        @Override
                        public void down() {
                            exits.toDock();
                        }
                    });
            root.addView(nowCard, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            nowCard.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> position());
            nowPlaying = new NowPlaying(activity, handler, this::showNowPlaying);
        }
        vacCard = new VacuumCard(activity, backdrop, new VacuumCard.Actions() {
            @Override
            public void call(String service) {
                vacuumCall(service);
            }

            @Override
            public void up() {
                exits.toTopBar();
            }

            @Override
            public void down() {
                if (nowShowing()) nowCard.defaultButton().requestFocus();
                else exits.toDock();
            }
        });
        root.addView(vacCard, new FrameLayout.LayoutParams((int) (190 * density), ViewGroup.LayoutParams.WRAP_CONTENT));
        vacCard.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> position());
    }

    void start() {
        if (nowPlaying != null) nowPlaying.start();
    }

    void stop() {
        if (nowPlaying != null) nowPlaying.stop();
        if (nowCard != null) nowCard.stop();
    }

    void setAllowed(boolean allowed) {
        cardAllowed = allowed;
        updateCard();
    }

    void houseChanged(HomeAssistant.Status status) {
        if (status != null && nowPlaying != null) nowPlaying.setAway(status.musicAway);
        updateVacCard();
    }

    boolean anyShowing() {
        return nowShowing() || vacShowing();
    }

    /** Down from the top bar: the higher card. False when no card shows. */
    boolean focusFromTop() {
        if (vacShowing()) vacCard.defaultButton().requestFocus();
        else if (nowShowing()) nowCard.defaultButton().requestFocus();
        else return false;
        return true;
    }

    /** Up from the dock: the lower card. */
    void focusFromDock() {
        (nowShowing() ? nowCard.defaultButton() : vacCard.defaultButton()).requestFocus();
    }

    private void showNowPlaying(NowPlaying.Track t) {
        nowCard.bind(t);
        updateCard();
    }

    private boolean nowShowing() {
        return nowCard != null && nowCard.getVisibility() == View.VISIBLE;
    }

    /** The card shows while something plays or is paused, unless focus is down in the grid rows. */
    void updateCard() {
        updateVacCard();
        if (nowCard == null) return;
        boolean show = nowCard.hasTrack() && cardAllowed;
        if (show && nowCard.getVisibility() != View.VISIBLE) {
            nowCard.setVisibility(View.VISIBLE);
            nowCard.post(() -> {
                position();
                nowCard.animate().alpha(1f).setDuration(300).start();
            });
        } else if (!show && nowCard.getVisibility() == View.VISIBLE) {
            if (nowCard.hasFocus()) exits.toDock();
            nowCard.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                if (!nowCard.hasTrack() || !cardAllowed) nowCard.setVisibility(View.GONE);
                position();   // the vacuum card moves down into its place
            }).start();
        }
    }

    /** At the right end of the dock band, on the line of the focused app's name; the vacuum card on top of it. */
    void position() {
        if (grid.getHeight() == 0) return;
        int[] g = new int[2], r = new int[2];
        grid.getLocationInWindow(g);
        root.getLocationInWindow(r);
        float bandTop = g[1] - r[1] + grid.getPaddingTop() + 6 * density - DockDecoration.PAD_DP * density;
        int right = Math.round(r[0] + root.getWidth() - (g[0] + grid.getWidth() - grid.getPaddingRight()));
        int bottom = Math.round(bandTop - 10 * density);
        if (nowCard != null && nowCard.getHeight() > 0) {
            place(nowCard, right, bottom - nowCard.getHeight());
            // The vacuum card goes on top of it while music shows, else in its place.
            if (nowShowing()) bottom -= nowCard.getHeight() + Math.round(12 * density);
        }
        if (vacCard != null && vacCard.getHeight() > 0) place(vacCard, right, bottom - vacCard.getHeight());
    }

    private static void place(View card, int right, int top) {
        // Margins, not setX/setY: focus search goes by layout position and ignores translation.
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
        if (lp.rightMargin != right || lp.topMargin != top || lp.gravity != (Gravity.TOP | Gravity.END)) {
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.leftMargin = 0;
            lp.rightMargin = right;
            lp.topMargin = top;
            card.setLayoutParams(lp);
        }
    }

    private boolean vacShowing() {
        return vacCard != null && vacCard.getVisibility() == View.VISIBLE;
    }

    /** Shows the vacuum card while the robot is out and the home screen's top part is in view, as the music card. */
    private void updateVacCard() {
        if (vacCard == null) return;
        HomeAssistant.Status st = haPill.status();
        boolean out = vacCard.bind(st == null ? null : st.vacuum);
        boolean show = out && cardAllowed;
        handler.removeCallbacks(vacRefresh);
        // While it is out, look again every 20 seconds, so the buttons follow what it does.
        if (out && activity.hasWindowFocus()) handler.postDelayed(vacRefresh, 20_000);
        if (show && vacCard.getVisibility() != View.VISIBLE) {
            vacCard.setVisibility(View.VISIBLE);
            vacCard.post(() -> {
                position();
                vacCard.animate().alpha(1f).setDuration(300).start();
            });
        } else if (!show && vacCard.getVisibility() == View.VISIBLE) {
            if (vacCard.hasFocus()) exits.toDock();
            vacCard.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                vacCard.setVisibility(View.GONE);
                position();
            }).start();
        }
    }

    private final Runnable vacRefresh = this::lookAtHouse;

    private void lookAtHouse() {
        haPill.refresh();
    }

    /** Pause, Weiter, Station: calls the robot, then looks again soon so the card shows its new state. */
    private void vacuumCall(String service) {
        HomeAssistant.Settings s = HomeAssistant.settings(activity);
        HomeAssistant.Status st = haPill.status();
        if (s == null || st == null || st.vacuum == null) return;
        String entity = st.vacuum.entity;
        Background.run(() -> {
            boolean ok = HomeAssistant.call(s, "vacuum", service, entity);
            activity.runOnUiThread(() -> {
                if (!ok) Toast.makeText(activity, activity.getString(R.string.ha_failed, st.vacuum.name),
                        Toast.LENGTH_SHORT).show();
                handler.postDelayed(haPill::refresh, 2500);
            });
        });
    }
}
