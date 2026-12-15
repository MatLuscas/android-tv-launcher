package io.github.customhome.launcher.core;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Work off the main thread, mostly the network. Threads are reused instead of made anew for each request, and there
 * is no limit on them: a slow download must never make a button press on the remote wait in a queue.
 */
public final class Background {
    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "TvHome.Background");
        t.setDaemon(true);
        return t;
    });

    private Background() {}

    public static void run(Runnable work) {
        POOL.execute(work);
    }
}
