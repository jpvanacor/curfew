package android.os;

/** Stands in for Android's clock since boot. The simulation moves it. */
public final class SystemClock {
    public static long elapsed = 3_600_000L;

    private SystemClock() {
    }

    public static long elapsedRealtime() {
        return elapsed;
    }

    public static long uptimeMillis() {
        return elapsed;
    }
}
