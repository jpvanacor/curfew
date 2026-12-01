package io.github.jpvanacor.curfew;

import android.content.Context;

/** Stands in for the watcher: counts how often it is told to look again. */
public final class WatchService {
    public static int looks;

    private WatchService() {
    }

    public static boolean isRunning() {
        return true;
    }

    public static void start(Context context) {
        looks++;
    }
}
