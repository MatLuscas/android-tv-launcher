package io.github.customhome.launcher.home;

/** A part of the top bar. Asked every minute and on coming back; it decides itself whether it needs the network. */
public interface TopBarPart {
    void refresh();
}
