package io.github.customhome.launcher.home;

import android.app.Activity;
import android.content.Intent;

import io.github.customhome.launcher.homeassistant.HomeAssistant;

/** What the menus and the parts of the top bar may ask of the home screen they live on. */
public interface HomeScreen {
    Activity activity();

    /** Opens an app or a settings screen with the home screen's way out. */
    void open(Intent intent);

    void showDockEditor();

    /** Something the greeting line mentions has changed (weather warning, waste pickup). */
    void updateGreeting();

    /** Rebuilds the tiles; focus stays where it is until restoreFocus. */
    void reloadTiles();

    void restoreFocus();

    /** A new look at Home Assistant, null when it did not answer. */
    void houseChanged(HomeAssistant.Status status);
}
