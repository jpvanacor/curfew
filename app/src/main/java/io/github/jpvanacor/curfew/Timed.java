package io.github.jpvanacor.curfew;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Timed apps: the rules, with no Android in them.
 *
 * <p>The apps on the list ask "how long?" when one of them is opened. The answer, at most the limit, starts a session:
 * that many minutes on the clock, for all the apps on the list together, whether one of them is in front or not.
 * When the session is over, all of them are blocked for the block time. After that the next one opened asks again.
 *
 * <p>Making the rules easier takes a day: taking an app off the list, a higher limit, a shorter block and switching
 * the whole thing off each start to count 24 hours after they were asked for. Stricter rules count at once. While it
 * is switched off nothing is held, so everything can be changed freely.
 *
 * <p>Time is measured by the clock that counts since the phone was switched on, so changing the phone's date or time
 * moves nothing. Only after a restart, when that clock has started again, the date and time are used.
 */
public final class Timed {
    public static final long MINUTE = 60_000L;
    /** An easier rule starts to count this long after it was asked for. */
    public static final long WAIT_MS = 24 * 60 * MINUTE;
    /**
     * A slip of the finger is not held for a day: an app can be taken off at once for this long after it was added,
     * and the switch turned off at once for this long after it was turned on.
     */
    public static final long GRACE_MS = 10 * MINUTE;

    public static final int DEFAULT_LIMIT = 30;
    public static final int DEFAULT_BLOCK = 120;
    public static final int MAX_LIMIT = 180;
    public static final int MIN_BLOCK = 5;
    public static final int MAX_BLOCK = 24 * 60;
    /** The lengths offered when an app asks, as far as the limit allows. The limit itself is always offered. */
    private static final int[] STEPS = {5, 10, 15, 20, 30, 45, 60, 90, 120};

    /** Nothing is running: the next timed app opened asks how long. */
    public static final int FREE = 0;
    /** A session is running: the timed apps open. */
    public static final int OPEN = 1;
    /** The session is over: the timed apps are blocked. */
    public static final int BLOCKED = 2;

    private Timed() {
    }

    /** A moment, by both of the phone's clocks. */
    public static final class Stamp {
        /** The phone's date and time, in milliseconds since 1970. */
        public final long wall;
        /** Milliseconds since the phone was switched on, sleep included. */
        public final long elapsed;
        /** Which switching-on that was (Android counts them), or -1 if the phone doesn't say. */
        public final int boot;

        public Stamp(long wall, long elapsed, int boot) {
            this.wall = wall;
            this.elapsed = elapsed;
            this.boot = boot;
        }
    }

    /**
     * How long ago a moment was, never negative. While the phone was not restarted since, by the clock since it was
     * switched on: the date and time can be changed without changing the answer. After a restart, by date and time.
     */
    public static long since(Stamp then, Stamp now) {
        if (then.boot == now.boot && now.elapsed >= then.elapsed) {
            return now.elapsed - then.elapsed;
        }
        return Math.max(0, now.wall - then.wall);
    }

    /** One app on the list. */
    public static final class App {
        /** When it was put on the list, or when the list was last switched on. */
        public Stamp added;
        /** When taking it off was asked for, or null: it leaves the list a day after that. */
        public Stamp leaving;

        public App(Stamp added) {
            this.added = added;
        }
    }

    /** What the user set, with the easier rules that are still waiting for their day to pass. */
    public static final class Rules {
        public boolean on;
        /** When it was switched on. */
        public Stamp onSince;
        /** When switching off was asked for, or null. */
        public Stamp offAsked;
        /** The most minutes one session can have. */
        public int limit = DEFAULT_LIMIT;
        /** A higher limit that is waiting (0: none), and when it was asked for. */
        public int limitNext;
        public Stamp limitAsked;
        /** Minutes the apps are blocked after a session. */
        public int block = DEFAULT_BLOCK;
        /** A shorter block that is waiting (0: none), and when it was asked for. */
        public int blockNext;
        public Stamp blockAsked;
        public final Map<String, App> apps = new TreeMap<>();

        /** True if apps are being watched: it is on and the list is not empty. */
        public boolean watching() {
            return on && !apps.isEmpty();
        }

        /** What the switch is meant to be: on, unless switching off is waiting. */
        public boolean wantedOn() {
            return on && offAsked == null;
        }

        /** The limit the user asked for last: the waiting one if there is one. */
        public int wantedLimit() {
            return limitNext > 0 ? limitNext : limit;
        }

        public int wantedBlock() {
            return blockNext > 0 ? blockNext : block;
        }

        /** The apps the user wants on the list: all of them except the ones that are leaving. */
        public Set<String> wantedApps() {
            Set<String> out = new TreeSet<>();
            for (Map.Entry<String, App> e : apps.entrySet()) {
                if (e.getValue().leaving == null) {
                    out.add(e.getKey());
                }
            }
            return out;
        }
    }

    /** One answer to "how long?": when it was given, the minutes, and the block that follows (as it was set then). */
    public static final class Session {
        public Stamp start;
        public int minutes;
        public int block;
    }

    /** Where a session stands. */
    public static final class State {
        public final int phase;
        /** OPEN: milliseconds left of the session. Otherwise 0. */
        public final long openLeft;
        /** OPEN or BLOCKED: milliseconds until the apps are free again, the block included. FREE: 0. */
        public final long freeIn;

        State(int phase, long openLeft, long freeIn) {
            this.phase = phase;
            this.openLeft = openLeft;
            this.freeIn = freeIn;
        }
    }

    private static final State NOTHING = new State(FREE, 0, 0);

    public static State state(Session s, Stamp now) {
        if (s == null || s.start == null) {
            return NOTHING;
        }
        long passed = since(s.start, now);
        long open = s.minutes * MINUTE;
        long all = open + s.block * MINUTE;
        if (passed < open) {
            return new State(OPEN, open - passed, all - passed);
        }
        if (passed < all) {
            return new State(BLOCKED, 0, all - passed);
        }
        return NOTHING;
    }

    /** The session that starts now with this answer. More than the limit becomes the limit. */
    public static Session start(Rules r, int minutes, Stamp now) {
        Session s = new Session();
        s.start = now;
        s.minutes = Math.max(1, Math.min(r.limit, minutes));
        s.block = r.block;
        return s;
    }

    /** The lengths to offer, shortest first: the usual steps below the limit, then the limit. */
    public static int[] choices(int limit) {
        List<Integer> out = new ArrayList<>();
        for (int step : STEPS) {
            if (step < limit) {
                out.add(step);
            }
        }
        out.add(Math.max(1, limit));
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = out.get(i);
        }
        return a;
    }

    public static int clampLimit(int minutes) {
        return Math.max(1, Math.min(MAX_LIMIT, minutes));
    }

    public static int clampBlock(int minutes) {
        return Math.max(MIN_BLOCK, Math.min(MAX_BLOCK, minutes));
    }

    /** How long until something asked for at that moment starts to count. 0 when its day has passed. */
    public static long waitLeft(Stamp asked, Stamp now) {
        return Math.max(0, WAIT_MS - since(asked, now));
    }

    /**
     * Lets the easier rules whose day has passed count from now. While it is off nothing is held, so whatever was
     * waiting counts at once. True if anything changed, so it has to be stored.
     */
    public static boolean settle(Rules r, Stamp now) {
        boolean changed = false;
        if (r.on && r.offAsked != null && waitLeft(r.offAsked, now) == 0) {
            r.on = false;
            changed = true;
        }
        boolean free = !r.on;
        if (free && (r.offAsked != null || r.onSince != null)) {
            r.offAsked = null;
            r.onSince = null;
            changed = true;
        }
        if (r.limitNext > 0 && (free || r.limitAsked == null || waitLeft(r.limitAsked, now) == 0)) {
            r.limit = r.limitNext;
            r.limitNext = 0;
            r.limitAsked = null;
            changed = true;
        }
        if (r.blockNext > 0 && (free || r.blockAsked == null || waitLeft(r.blockAsked, now) == 0)) {
            r.block = r.blockNext;
            r.blockNext = 0;
            r.blockAsked = null;
            changed = true;
        }
        for (Iterator<Map.Entry<String, App>> it = r.apps.entrySet().iterator(); it.hasNext(); ) {
            App a = it.next().getValue();
            if (a.leaving != null && (free || waitLeft(a.leaving, now) == 0)) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    /**
     * True if saving this would hold something at once that can't be taken back at once: switching it on, a lower
     * limit or a longer block while it is (or goes) on. The screen asks before it saves that.
     */
    public static boolean binds(Rules r, boolean on, int limit, int block) {
        if (!on) {
            return false;
        }
        return !r.wantedOn() || clampLimit(limit) < r.limit || clampBlock(block) > r.block;
    }

    /**
     * The user saved the settings screen: what is stricter counts now, what is easier waits a day from now. Asking
     * again for something that is already waiting does not start its day again. Taking back an easier rule that was
     * waiting (leaving the app on the list after all, the switch on after all) drops it.
     */
    public static void change(Rules r, boolean on, int limit, int block, Collection<String> apps, Stamp now) {
        settle(r, now);
        limit = clampLimit(limit);
        block = clampBlock(block);
        if (r.on && !on && r.onSince != null && since(r.onSince, now) < GRACE_MS) {
            // Switched on a moment ago: off again at once.
            r.on = false;
            settle(r, now);
        }
        if (!r.on) {
            // Off: nothing is held. Everything is taken as typed, and switching on starts every app's grace.
            r.limit = limit;
            r.block = block;
            r.limitNext = 0;
            r.limitAsked = null;
            r.blockNext = 0;
            r.blockAsked = null;
            r.offAsked = null;
            r.apps.keySet().retainAll(new TreeSet<>(apps));
            for (String pkg : apps) {
                r.apps.put(pkg, new App(now));
            }
            r.on = on;
            r.onSince = on ? now : null;
            return;
        }
        if (on) {
            r.offAsked = null;
        } else if (r.offAsked == null) {
            r.offAsked = now;
        }
        if (limit <= r.limit) {
            r.limit = limit;
            r.limitNext = 0;
            r.limitAsked = null;
        } else {
            if (!(r.limitNext > 0 && limit <= r.limitNext && r.limitAsked != null)) {
                r.limitAsked = now;
            }
            r.limitNext = limit;
        }
        if (block >= r.block) {
            r.block = block;
            r.blockNext = 0;
            r.blockAsked = null;
        } else {
            if (!(r.blockNext > 0 && block >= r.blockNext && r.blockAsked != null)) {
                r.blockAsked = now;
            }
            r.blockNext = block;
        }
        Set<String> wanted = new TreeSet<>(apps);
        for (String pkg : wanted) {
            App a = r.apps.get(pkg);
            if (a == null) {
                r.apps.put(pkg, new App(now));
            } else {
                a.leaving = null;
            }
        }
        for (Iterator<Map.Entry<String, App>> it = r.apps.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, App> e = it.next();
            if (wanted.contains(e.getKey())) {
                continue;
            }
            App a = e.getValue();
            if (a.added != null && since(a.added, now) < GRACE_MS) {
                it.remove();
            } else if (a.leaving == null) {
                a.leaving = now;
            }
        }
    }
}
