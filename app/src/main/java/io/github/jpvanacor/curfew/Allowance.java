package io.github.jpvanacor.curfew;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A schedule with an allowance. During each of its times its apps can be used for so many minutes, all of them
 * together; after that they are blocked until that time ends. Outside its times it does nothing.
 *
 * Each time starts with the full allowance. Nothing is carried over from one time to the next, and a time that
 * follows right after another has its own: two times back to back are two allowances.
 * When two times of one schedule overlap, time on its apps counts in both, and the schedule blocks while either has
 * nothing left.
 *
 * No Android classes here, so the unit tests run on the JVM.
 */
final class Allowance {
    /** What was used is kept for the times that started within this many days of today. Older entries are dropped. */
    static final int KEEP_DAYS = 2;

    private static final State CLOSED = new State(false, -1, 0, -1, -1);

    private Allowance() {
    }

    /** One time of a schedule that is running. */
    static final class Run {
        /** Names this time on this day (the day it started, and its start). It stays the same until the time ends. */
        final long key;
        /** When it ends (wall clock, epoch milliseconds). */
        final long endsAt;

        Run(long key, long endsAt) {
            this.key = key;
            this.endsAt = endsAt;
        }
    }

    /** Where a schedule with an allowance stands at one moment. */
    static final class State {
        /** One of its times is running. */
        final boolean open;
        /** Until when it blocks, because a running time has nothing left; -1 while it does not block. */
        final long blockedUntil;
        /** While it is open and does not block: the least that is left among its running times, in milliseconds. */
        final long leftMs;
        /** When the running time with the least left ends; -1 when none runs. */
        final long leftUntil;
        /** The latest end among its running times; -1 when none runs. */
        final long openUntil;

        State(boolean open, long blockedUntil, long leftMs, long leftUntil, long openUntil) {
            this.open = open;
            this.blockedUntil = blockedUntil;
            this.leftMs = leftMs;
            this.leftUntil = leftUntil;
            this.openUntil = openUntil;
        }
    }

    /**
     * The key of a time: the day it started (days since 1970, in the phone's time zone) and its start, in minutes
     * after midnight. A time that runs past midnight keeps the key of the day it started.
     */
    static long key(long epochDay, int startMinute) {
        return epochDay * ScheduleMath.MINUTES_PER_DAY + startMinute;
    }

    static long dayOf(long key) {
        return Math.floorDiv(key, (long) ScheduleMath.MINUTES_PER_DAY);
    }

    /** The times that are running at this moment. */
    static List<Run> running(List<Window> windows, ZonedDateTime now) {
        List<Run> out = new ArrayList<>();
        int dayIndex = now.getDayOfWeek().getValue() - 1;
        int minute = now.getHour() * 60 + now.getMinute();
        long today = now.toLocalDate().toEpochDay();
        ZonedDateTime minuteStart = now.truncatedTo(ChronoUnit.MINUTES);
        for (Window w : windows) {
            int ago = ScheduleMath.startedDaysAgo(w.days, w.start, w.end, dayIndex, minute);
            if (ago < 0) {
                continue;
            }
            int left = w.remainingMinutes(dayIndex, minute);
            out.add(new Run(key(today - ago, w.start), minuteStart.plusMinutes(left).toInstant().toEpochMilli()));
        }
        return out;
    }

    private static long usedOf(Map<Long, Long> used, long key) {
        Long v = used == null ? null : used.get(key);
        return v == null ? 0 : Math.max(0, v);
    }

    /**
     * Where the schedule stands.
     *
     * @param runs    its running times
     * @param used    milliseconds used so far, by key (null: nothing was used)
     * @param limitMs the allowance of each time
     */
    static State state(List<Run> runs, Map<Long, Long> used, long limitMs) {
        if (runs.isEmpty()) {
            return CLOSED;
        }
        long blockedUntil = -1;
        long openUntil = -1;
        long left = Long.MAX_VALUE;
        long leftUntil = -1;
        for (Run r : runs) {
            long l = Math.max(0, limitMs - usedOf(used, r.key));
            openUntil = Math.max(openUntil, r.endsAt);
            if (l == 0) {
                blockedUntil = Math.max(blockedUntil, r.endsAt);
            }
            if (l < left || (l == left && r.endsAt > leftUntil)) {
                left = l;
                leftUntil = r.endsAt;
            }
        }
        return new State(true, blockedUntil, left, leftUntil, openUntil);
    }

    /**
     * Time spent on the schedule's apps: it counts in every running time that still has some left.
     * True when one of them reached its allowance by it.
     */
    static boolean add(List<Run> runs, Map<Long, Long> used, long limitMs, long ms) {
        if (ms <= 0) {
            return false;
        }
        boolean ranOut = false;
        Set<Long> done = new HashSet<>();
        for (Run r : runs) {
            if (!done.add(r.key)) {
                // Two times that start together are one time here.
                continue;
            }
            long before = usedOf(used, r.key);
            if (before >= limitMs) {
                continue;
            }
            long after = Math.min(limitMs, before + ms);
            used.put(r.key, after);
            ranOut |= after >= limitMs;
        }
        return ranOut;
    }

    /** Drops what was used in times that started more than KEEP_DAYS from today. True if something was dropped. */
    static boolean prune(Map<Long, Long> used, long today) {
        boolean dropped = false;
        for (Iterator<Long> it = used.keySet().iterator(); it.hasNext(); ) {
            long day = dayOf(it.next());
            if (day < today - KEEP_DAYS || day > today + KEEP_DAYS) {
                it.remove();
                dropped = true;
            }
        }
        return dropped;
    }
}
