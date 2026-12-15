package io.github.customhome.launcher.media;

/** Something that runs in the media listener while the TV is on: it keeps an eye on what plays, over any app. */
public interface Watcher {
    void start();

    void stop();
}
