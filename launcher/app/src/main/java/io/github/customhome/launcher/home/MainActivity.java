package io.github.customhome.launcher.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import io.github.customhome.launcher.R;
import io.github.customhome.launcher.clock.ClockDream;
import io.github.customhome.launcher.core.Config;
import io.github.customhome.launcher.homeassistant.HaPill;
import io.github.customhome.launcher.homeassistant.HomeAssistant;
import io.github.customhome.launcher.menu.InputsMenu;
import io.github.customhome.launcher.menu.Menus;
import io.github.customhome.launcher.menu.NetworkMenu;
import io.github.customhome.launcher.menu.SettingsMenu;
import io.github.customhome.launcher.photo.HomePhoto;
import io.github.customhome.launcher.ui.Backdrop;
import io.github.customhome.launcher.ui.Fonts;
import io.github.customhome.launcher.ui.GlassDrawable;
import io.github.customhome.launcher.waste.WasteLine;
import io.github.customhome.launcher.weather.HomeWeather;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * tvOS style home: black, a pinned dock row, an app grid, and one glass highlight that springs between tiles.
 */
public class MainActivity extends Activity implements AppAdapter.TileListener, HomeScreen {

    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    /** Tiles per grid row below the dock (res/values/config.xml, grid_columns). Set in onCreate. */
    static int GRID_COLUMNS = 5;
    private static final long MINUTE_MS = 60_000L;
    private AppAdapter adapter;
    private RecyclerView grid;
    private FrameLayout root;
    private TextView reorderHint;
    /** The top bar, in the order Left and Right go through it. */
    private TextView weather, waste, ha, btnWifi;
    private View btnInputs, btnSettings, btnPhoto;
    /** True while the home screen is in front: its pill already shows what HaNotices would put on a card. */
    public static volatile boolean inFront;
    /** The blurred picture behind the glass (photo of the day). */
    private final Backdrop backdrop = new Backdrop();
    // Static so they survive the activity being destroyed while another app is open (low-memory TVs,
    // or Developer options → "Don't keep activities"); they only reset when the process dies.
    private static int lastFocused = 0;
    /** App of the last focused tile, so focus follows it when the app list changes. */
    private static String lastFocusedKey;
    private float density;
    /** Saved dock order wins over config.xml. */
    private List<String> dockApps = Collections.emptyList();
    /** Saved non-dock app order; the normal label order remains the fresh-install fallback. */
    private List<String> appOrder = Collections.emptyList();
    /** Non-modal, on-home-screen reorder mode entered by holding OK on a tile. */
    private boolean reorderMode;
    private int reorderPosition = -1;

    // The parts of the home screen that live in their own classes. Null only for homePhoto: off with a wallpaper.
    private Menus menus;
    private SettingsMenu settingsMenu;
    private NetworkMenu networkMenu;
    private InputsMenu inputsMenu;
    private HomeWeather homeWeather;
    private WasteLine wasteLine;
    private HomePhoto homePhoto;
    private HaPill haPill;
    private final List<TopBarPart> topBarParts = new ArrayList<>();
    private TileHighlight highlight;
    private DockCards dockCards;
    private GreetingLine greetingLine;
    private LaunchAnimation launch;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Refreshes the network pill when the connection changes: at boot Wi-Fi often connects after Home is shown. */
    private final ConnectivityManager.NetworkCallback networkCallback = new NetworkLabelCallback();
    /** Shows the Inputs pill once the TV registers an input: at boot HDMI inputs can appear after Home is shown. */
    private final TvInputManager.TvInputCallback inputCallback = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputAdded(String inputId) {
            inputsMenu.updateButton();
        }

        @Override
        public void onInputRemoved(String inputId) {
            inputsMenu.updateButton();
        }
    };
    private final IntentFilter packageFilter = new IntentFilter();
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Updates send REMOVED followed by ADDED; keep the tile until the new APK is ready.
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            reloadApps(false);
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            refreshTopBar();
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    private final class NetworkLabelCallback extends ConnectivityManager.NetworkCallback {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(networkMenu::refresh);
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(networkMenu::refresh);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ClockDream.keepDelay(this);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        Config cfg = Config.load(this);
        COLUMNS = cfg.columns;
        GRID_COLUMNS = cfg.gridColumns;

        root = findViewById(R.id.root);
        reorderHint = findViewById(R.id.reorderHint);
        weather = findViewById(R.id.weather);
        waste = findViewById(R.id.waste);
        ha = findViewById(R.id.ha);
        btnWifi = findViewById(R.id.btnWifi);
        btnInputs = findViewById(R.id.btnInputs);
        btnSettings = findViewById(R.id.btnSettings);
        btnPhoto = findViewById(R.id.btnPhoto);

        menus = new Menus(this, root, backdrop);
        networkMenu = new NetworkMenu(this, menus, handler, btnWifi);
        inputsMenu = new InputsMenu(this, menus, btnInputs, cfg);
        homeWeather = new HomeWeather(this, menus, handler, weather, cfg);
        wasteLine = new WasteLine(this, menus, handler, waste, findViewById(R.id.wasteSep));
        haPill = new HaPill(this, menus, handler, ha, findViewById(R.id.haSep));
        settingsMenu = new SettingsMenu(this, menus, haPill);
        topBarParts.addAll(Arrays.asList(networkMenu, homeWeather, wasteLine, haPill));
        if (cfg.homePhoto) {
            homePhoto = new HomePhoto(this, menus, handler, backdrop);
            topBarParts.add(homePhoto);
        }

        setUpGrid(cfg);
        highlight = new TileHighlight(root, grid, findViewById(R.id.glass), findViewById(R.id.heroName), density);
        setUpTopBar();
        dockCards = new DockCards(this, root, grid, backdrop, handler, cfg, haPill, new DockCards.Exits() {
            @Override
            public void toTopBar() {
                btnSettings.requestFocus();
            }

            @Override
            public void toDock() {
                focusTile(lastFocused % COLUMNS);
            }
        });
        greetingLine = new GreetingLine(this, root, findViewById(R.id.greeting), homeWeather, wasteLine, handler);
        launch = new LaunchAnimation(this, root, handler);

        // Hide the glass when focus leaves the tiles.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            boolean onTile = newF != null && newF.getId() == R.id.card;
            if (!onTile) {
                highlight.hideGlass();
                highlight.hideName();
            }
        });

        greetingLine.applyTestHooks(getIntent());
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packageFilter.addDataScheme("package");

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.registerCallback(inputCallback, handler);
        if (cm != null) {
            cm.registerDefaultNetworkCallback(networkCallback);
        }
    }

    @Override
    public void updateGreeting() {
        greetingLine.update();
    }

    @Override
    public Activity activity() {
        return this;
    }

    @Override
    public void houseChanged(HomeAssistant.Status status) {
        dockCards.houseChanged(status);
    }

    private void setUpGrid(Config cfg) {
        dockApps = DockEditor.loadDock(this, cfg.dockApps, COLUMNS);
        appOrder = DockEditor.loadAppOrder(this, dockApps);

        grid = findViewById(R.id.grid);
        // Spans = lcm of both row widths, so the dock row and grid rows each split it evenly.
        int gcd = COLUMNS, rem = GRID_COLUMNS;
        while (rem != 0) { int t = gcd % rem; gcd = rem; rem = t; }
        final int spans = COLUMNS / gcd * GRID_COLUMNS;
        GridLayoutManager glm = new GridLayoutManager(this, spans);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return spans / (position < COLUMNS ? COLUMNS : GRID_COLUMNS);
            }
        });
        grid.setLayoutManager(glm);
        grid.setHasFixedSize(true);
        grid.setItemAnimator(null);
        grid.addItemDecoration(new DockDecoration(COLUMNS, density, backdrop));
        backdrop.register(grid);
        grid.setLayoutAnimation(new LayoutAnimationController(
                AnimationUtils.loadAnimation(this, R.anim.tile_enter), 0.06f));
        adapter = new AppAdapter(this, this, COLUMNS, cfg, dockApps, appOrder);
        grid.setAdapter(adapter);

        // tvOS layout: push the dock row towards the bottom of the screen, leaving room for
        // rows_below_dock grid rows under it; the rest of the grid stays below until you press Down.
        int rowsBelowDock = cfg.rowsBelowDock;
        TextView heroName = findViewById(R.id.heroName);
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            // Item height follows the tile size, which follows the column count (AppAdapter.tileWidthPx).
            int inner = (r - l) - grid.getPaddingLeft() - grid.getPaddingRight();
            int dockH = AppAdapter.itemHeightPx(AppAdapter.tileHeightPx(AppAdapter.tileWidthPx(inner, COLUMNS,
                    density)), density);
            int gridH = AppAdapter.itemHeightPx(AppAdapter.tileHeightPx(AppAdapter.tileWidthPx(inner, GRID_COLUMNS,
                    density)), density);
            int dockRow = dockH + (int) ((6 + 12) * density);   // item height plus DockDecoration offsets
            int gridRows = gridH * rowsBelowDock;
            int want = Math.max(0, h - dockRow - gridRows - (int) (30 * density));
            if (grid.getPaddingTop() != want) {
                grid.setPadding(grid.getPaddingLeft(), want, grid.getPaddingRight(), grid.getPaddingBottom());
            }
            // The app area is centred (dimen apps_width): line the big app name up with the dock's left edge.
            int[] gl = new int[2], rl = new int[2];
            grid.getLocationInWindow(gl);
            root.getLocationInWindow(rl);
            int heroStart = gl[0] - rl[0] + grid.getPaddingLeft() + (int) (12 * density);
            ViewGroup.MarginLayoutParams hlp = (ViewGroup.MarginLayoutParams) heroName.getLayoutParams();
            if (hlp.getMarginStart() != heroStart) {
                hlp.setMarginStart(heroStart);
                heroName.setLayoutParams(hlp);
            }
            grid.post(dockCards::position);
        });
    }

    private void setUpTopBar() {
        Fonts.apply(waste, 400);
        Fonts.apply(ha, 400);
        weather.setOnClickListener(v -> homeWeather.showForecast());
        waste.setOnClickListener(v -> wasteLine.showCard());
        ha.setOnClickListener(v -> haPill.showCard());
        btnWifi.setOnClickListener(v -> networkMenu.show());
        btnInputs.setOnClickListener(v -> inputsMenu.show());
        btnSettings.setOnClickListener(v -> settingsMenu.show());
        btnWifi.setOnLongClickListener(v -> {
            open(new Intent(Settings.ACTION_WIFI_SETTINGS));
            return true;
        });
        btnPhoto.setVisibility(homePhoto != null ? View.VISIBLE : View.GONE);
        if (homePhoto != null) btnPhoto.setOnClickListener(v -> homePhoto.showMenu());

        // Liquid glass top buttons: the blurred photo behind them; solid white while focused.
        for (View pill : new View[] {btnInputs, btnWifi, btnSettings, btnPhoto}) {
            pill.setBackground(GlassDrawable.button(pill, backdrop, 15 * density, density));
        }
        for (View icon : new View[] {btnPhoto, btnInputs, btnSettings}) {
            menus.smallIcon((TextView) icon, ((TextView) icon).getCompoundDrawablesRelative()[0]);
        }

        // The left side of the bar: Left and Right along it, Up to the weather, Down back to the dock.
        weather.setOnKeyListener(barKeys(() -> weather, () -> firstVisible(waste, ha, btnWifi)));
        waste.setOnKeyListener(barKeys(() -> weather, () -> firstVisible(ha, btnWifi)));
        ha.setOnKeyListener(barKeys(() -> firstVisible(waste, weather), () -> btnWifi));

        // Keep focus on the top bar at its ends and at the top: Android's focus finder would otherwise
        // jump to a tile far below when there is nothing in that direction.
        View.OnKeyListener pillKeys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                // The cards when they show, else back to the dock tile Up came from, not wherever the focus finder lands.
                if (!dockCards.focusFromTop()) focusTile(lastFocused % COLUMNS);
                return true;
            }
            ViewGroup bar = findViewById(R.id.topButtons);
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                // The left end is the first visible pill (Wi-Fi); Left from there goes to the left side of the bar.
                for (int i = 0; i < bar.getChildCount(); i++) {
                    View c = bar.getChildAt(i);
                    if (c.getVisibility() != View.VISIBLE) continue;
                    if (c != v) return false;
                    firstVisible(ha, waste, weather).requestFocus();
                    return true;
                }
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                // The right end is the last visible pill (Settings).
                for (int i = bar.getChildCount() - 1; i >= 0; i--) {
                    View c = bar.getChildAt(i);
                    if (c.getVisibility() == View.VISIBLE) return c == v;
                }
            }
            return false;
        };
        for (View pill : new View[] {btnInputs, btnWifi, btnSettings, btnPhoto}) pill.setOnKeyListener(pillKeys);
    }

    /** Which view Left or Right leads to can change (entries come and go), so they are asked for at the key press. */
    private View.OnKeyListener barKeys(Supplier<View> left, Supplier<View> right) {
        return (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    weather.requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    left.get().requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    right.get().requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    focusTile(lastFocused % COLUMNS);
                    return true;
                default:
                    return false;
            }
        };
    }

    /** The first of these on screen; the last one is always there. */
    private static View firstVisible(View... views) {
        for (View v : views) if (v.getVisibility() == View.VISIBLE) return v;
        return views[views.length - 1];
    }

    private void refreshTopBar() {
        greetingLine.update();
        for (TopBarPart part : topBarParts) part.refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        launch.back();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, packageFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(packageReceiver, packageFilter);
        }
        reloadApps(true);
        refreshTopBar();
        inputsMenu.updateButton();
        wasteLine.seen();
        greetingLine.celebrate();
        handler.postDelayed(minuteTick, MINUTE_MS);
        dockCards.start();
    }

    /**
     * Home pressed (from an app or on the home screen itself): like tvOS, back to the first dock app
     * with the grid at the top, so the entrance animation never plays over a scroll from the bottom rows.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        greetingLine.applyTestHooks(intent);
        if (lastFocused < COLUMNS || adapter.getItemCount() == 0) return;
        menus.dismiss();
        lastFocused = 0;
        lastFocusedKey = adapter.keyAt(0);
        grid.stopScroll();
        grid.scrollToPosition(0);
        if (hasWindowFocus()) grid.post(() -> focusTile(0));
    }

    /** Rebuilds the tiles, then puts focus back where it was. */
    private void reloadApps(boolean animate) {
        // Capture the app before rebinding can move focus and overwrite its key.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        final boolean restoreFocus = animate || grid.hasFocus();
        if (restoreFocus) {
            highlight.reset();
        }
        reloadTiles();
        if (animate) grid.scheduleLayoutAnimation();

        if (restoreFocus) {
            // Follow the same app, or the nearest remaining slot when it was removed.
            restoreFocus();
        } else {
            // A package change must not steal focus from a top button or the Inputs popup.
            int pos = adapter.positionOf(returnKey);
            lastFocused = Math.max(0, Math.min(pos >= 0 ? pos : returnSlot, adapter.getItemCount() - 1));
            lastFocusedKey = adapter.keyAt(lastFocused);
            if (pos < 0) highlight.hideName();
        }
    }

    @Override
    public void reloadTiles() {
        // Read these before reload(): rebinding can move focus to the first tile and overwrite them.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        adapter.reload();
        lastFocusedKey = returnKey;
        lastFocused = returnSlot;
    }

    /**
     * Return to the app we left from, or the same slot if that app is gone. Always refocus: after
     * reload() the view that holds focus may no longer show the app it had.
     */
    @Override
    public void restoreFocus() {
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        grid.post(() -> {
            int pos = adapter.positionOf(returnKey);
            focusTile(pos >= 0 ? pos : returnSlot);
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        inFront = false;
        unregisterReceiver(packageReceiver);
        handler.removeCallbacks(minuteTick);
        dockCards.stop();
        menus.dismiss();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        wasteLine.destroy();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.unregisterCallback(inputCallback);
        if (cm != null) {
            cm.unregisterNetworkCallback(networkCallback);
        }
    }

    @Override
    public void onBackPressed() {
        if (menus.open != null) {
            menus.dismiss();
            return;
        }
        if (reorderMode) {
            finishReorder();
            return;
        }
        // Home screen: Back goes nowhere.
    }

    // ---- glass highlight -------------------------------------------------------------------------

    @Override
    public void onTileFocused(int position, View card) {
        lastFocused = position;
        lastFocusedKey = adapter.keyAt(position);
        Rect r = highlight.moveTo(card);
        View item = (View) card.getParent();
        if (position < COLUMNS) {
            // Dock: park it at the bottom of the screen and show the top shelf for this app.
            int decoratedTop = item.getTop() - (int) (6 * density);
            int dy = decoratedTop - grid.getPaddingTop();
            if (Math.abs(dy) > 1) grid.smoothScrollBy(0, dy);
            dockCards.setAllowed(true);
            highlight.showName(adapter.labelAt(position), r.top - dy);
        } else {
            dockCards.setAllowed(false);
            highlight.hideName();
            // Scroll just enough so the whole glass (not only the tile) is visible.
            int pad = (int) highlight.glassPad();
            Rect want = new Rect(0, -pad * 2, item.getWidth(), item.getHeight() + pad);
            grid.requestChildRectangleOnScreen(item, want, false);
        }
    }

    // ---- navigation ------------------------------------------------------------------------------

    @Override
    public boolean onTileVerticalKey(int position, int keyCode) {
        if (reorderMode) {
            int current = reorderPosition >= 0 ? reorderPosition : position;
            int moved = adapter.moveForReorder(current, keyCode);
            if (moved >= 0 && moved != current) {
                reorderPosition = moved;
                lastFocused = moved;
                lastFocusedKey = adapter.keyAt(moved);
                // Persist each move immediately. OK and Back are deliberately identical: both
                // simply leave move mode, without a second confirm/cancel decision.
                dockApps = adapter.dockApps();
                appOrder = adapter.appOrder();
                DockEditor.saveDock(this, dockApps);
                DockEditor.saveAppOrder(this, appOrder);
                // Let RecyclerView's move animator place the tile, then put focus back on the
                // moving card. The delayed refocus is important: during notifyItemMoved the old
                // holder can still report itself as focused for one layout pass.
                grid.postDelayed(() -> {
                    if (reorderMode && reorderPosition == moved) focusTile(moved);
                }, 220L);
            }
            return true;
        }
        int count = adapter.getItemCount();
        int target;
        // Horizontal: swallow the key at a row's ends so focus never wraps to the next row or
        // escapes up into the top bar. Mid-row moves fall through to the default focus search.
        // The dock row has COLUMNS slots, every grid row below it GRID_COLUMNS.
        boolean dock = position < COLUMNS;
        int g = position - COLUMNS;                        // index within the grid, when not in the dock
        int col = dock ? position : g % GRID_COLUMNS;
        int width = dock ? COLUMNS : GRID_COLUMNS;
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return col == 0;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return col == width - 1 || position == count - 1;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (dock && dockCards.anyShowing() && col >= COLUMNS / 2) {   // right half: the cards above it
                dockCards.focusFromDock();
                return true;
            }
            if (dock) {
                // Dock row: up to the top bar, deterministically: the left half to the weather and date
                // (never the waste entry beside them), the right half to the first button.
                View up = col < COLUMNS / 2 && weather.getVisibility() == View.VISIBLE ? weather : btnWifi;
                up.requestFocus();
                return true;
            }
            if (g < GRID_COLUMNS) {
                // First grid row: the dock slot under the same horizontal spot.
                target = Math.min((int) ((col + 0.5f) / GRID_COLUMNS * COLUMNS), Math.min(COLUMNS, count) - 1);
            } else {
                target = position - GRID_COLUMNS;
            }
        } else if (dock) {
            if (count <= COLUMNS) return true;             // nothing below the dock
            target = Math.min(COLUMNS + (int) ((col + 0.5f) / COLUMNS * GRID_COLUMNS), count - 1);
        } else {
            int lastRowStart = COLUMNS + ((count - 1 - COLUMNS) / GRID_COLUMNS) * GRID_COLUMNS;
            if (position >= lastRowStart) return true;     // already on the last row: stay put
            target = Math.min(position + GRID_COLUMNS, count - 1);
        }
        focusTile(target);
        return true;
    }

    private void focusTile(int position) {
        if (adapter.getItemCount() == 0) {
            btnWifi.requestFocus();
            return;
        }
        int candidate = Math.max(0, Math.min(position, adapter.getItemCount() - 1));
        if (!adapter.isFocusableAt(candidate)) {
            int right = candidate;
            while (right < adapter.getItemCount() && !adapter.isFocusableAt(right)) right++;
            int left = candidate - 1;
            while (left >= 0 && !adapter.isFocusableAt(left)) left--;
            candidate = right < adapter.getItemCount() ? right : left;
        }
        if (candidate < 0) {
            btnWifi.requestFocus();
            return;
        }
        final int pos = candidate;
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            View card = vh.itemView.findViewById(R.id.card);
            // Already focused (e.g. back from an app): no focus change fires, so restore the glass by hand.
            if (card.isFocused()) onTileFocused(pos, card);
            else card.requestFocus();
            return;
        }
        // Not laid out yet: scroll there, then focus once the scroll settles.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;
                rv.removeOnScrollListener(this);
                RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(pos);
                View target = h != null ? h.itemView.findViewById(R.id.card) : rv.getChildAt(0);
                if (target != null) target.requestFocus();
            }
        });
        grid.smoothScrollToPosition(pos);
    }

    @Override
    public void showDockEditor() {
        createDockEditor().show();
    }

    private DockEditor createDockEditor() {
        final List<String> fallback = new ArrayList<>(dockApps);
        Runnable refreshDockAndApps = () -> {
            dockApps = DockEditor.loadDock(this, fallback, COLUMNS);
            appOrder = DockEditor.loadAppOrder(this, dockApps);
            adapter.setDockApps(dockApps);
            adapter.setAppOrder(appOrder);
            reloadTiles();
            restoreFocus();
        };
        return new DockEditor(this, dockApps, COLUMNS, () -> refreshDockAndApps.run(), () -> {
            appOrder = DockEditor.loadAppOrder(this, dockApps);
            adapter.setAppOrder(appOrder);
            reloadTiles();
            restoreFocus();
        });
    }

    @Override
    public void onTileLongPressed(int position) {
        if (reorderMode || (!adapter.isDockPosition(position) && !adapter.isReorderableAppAt(position))) return;
        reorderMode = true;
        reorderPosition = position;
        DefaultItemAnimator moveAnimator = new DefaultItemAnimator();
        moveAnimator.setMoveDuration(180L);
        grid.setItemAnimator(moveAnimator);
        reorderHint.setVisibility(View.VISIBLE);
        reorderHint.setAlpha(0f);
        reorderHint.setTranslationY(10 * density);
        reorderHint.animate().alpha(1f).translationY(0f).setDuration(180).start();
        View card = tileCardAt(position);
        if (card != null) {
            card.animate().scaleX(AppAdapter.FOCUS_SCALE * 1.06f)
                    .scaleY(AppAdapter.FOCUS_SCALE * 1.06f)
                    .setDuration(180).start();
        }
    }

    @Override
    public boolean onTileClicked(int position) {
        if (!reorderMode) return false;
        finishReorder();
        return true;
    }

    private View tileCardAt(int position) {
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView.findViewById(R.id.card);
    }

    private void finishReorder() {
        if (!reorderMode) return;
        View selectedCard = tileCardAt(reorderPosition);
        if (selectedCard != null) {
            selectedCard.animate().scaleX(AppAdapter.FOCUS_SCALE)
                    .scaleY(AppAdapter.FOCUS_SCALE)
                    .setDuration(160).start();
        }
        reorderMode = false;
        reorderPosition = -1;
        grid.setItemAnimator(null);
        reorderHint.animate().alpha(0f).translationY(10 * density).setDuration(150)
                .withEndAction(() -> reorderHint.setVisibility(View.GONE)).start();
    }

    /** Opens an app or a settings screen the way the tiles do, with the home screen's way out. */
    @Override
    public void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            launchAnimated(() -> {
                try {
                    startActivity(i, android.app.ActivityOptions.makeCustomAnimation(this, R.anim.app_open_enter,
                            R.anim.app_open_exit).toBundle());
                } catch (ActivityNotFoundException e) {
                    launch.back();
                    Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                }
            });
        } catch (RuntimeException e) {
            launch.back();
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** Left/Right inside an open menu belong to the menus. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return menus.dispatchKey(event) || super.dispatchKeyEvent(event);
    }

    @Override
    public void launchAnimated(Runnable start) {
        menus.dismiss();
        launch.out(start);
    }
}
