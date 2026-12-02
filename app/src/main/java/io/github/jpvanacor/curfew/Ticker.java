package io.github.jpvanacor.curfew;

/**
 * Turns the watcher's looks at the phone into time spent on an app with an allowance.
 * The stretch between two looks counts only when such an app was in front at both, so a look that finds the app just
 * opened, or the screen just turned on, adds nothing. It never counts time that was not spent: at worst it misses
 * the stretch before the first look of each visit (well under a second).
 *
 * No Android classes here, so the unit tests run on the JVM.
 */
final class Ticker {
    /** The watcher looks every 600 ms. A much longer gap means it was held up: only this much of it is counted. */
    static final long MAX_STEP_MS = 2_000;

    private long lastAt;
    private boolean was;

    /**
     * One look.
     *
     * @param at    the clock that counts time since boot, in milliseconds
     * @param timed an app with an allowance is in front now, with the screen on and the phone unlocked
     * @return the milliseconds to count for it
     */
    long step(long at, boolean timed) {
        long gap = at - lastAt;
        long add = timed && was && gap > 0 ? Math.min(gap, MAX_STEP_MS) : 0;
        lastAt = at;
        was = timed;
        return add;
    }

    /** Nothing is being timed: the next look starts a new stretch. */
    void pause() {
        was = false;
    }
}
