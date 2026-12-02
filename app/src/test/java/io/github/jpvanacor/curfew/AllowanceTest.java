package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class AllowanceTest {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final long MIN = 60_000L;
    private static final int MON = 0;
    private static final int TUE = 1;
    private static final int WED = 2;

    /** Monday 30 November 2026 is day 0; the times are on the wall clock of São Paulo. */
    private static ZonedDateTime at(int day, int hour, int minute, int second) {
        return ZonedDateTime.of(2026, 11, 30, 0, 0, 0, 0, ZONE).plusDays(day).plusHours(hour).plusMinutes(minute).plusSeconds(second);
    }

    private static ZonedDateTime at(int day, int hour, int minute) {
        return at(day, hour, minute, 0);
    }

    private static long ms(int day, int hour, int minute) {
        return at(day, hour, minute).toInstant().toEpochMilli();
    }

    private static int m(int hour, int minute) {
        return hour * 60 + minute;
    }

    private static List<Window> evening() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(ScheduleMath.ALL_DAYS, m(19, 0), m(22, 15)));
        return w;
    }

    private static Allowance.State state(List<Window> windows, Map<Long, Long> used, int limitMinutes, ZonedDateTime now) {
        return Allowance.state(Allowance.running(windows, now), used, limitMinutes * MIN);
    }

    private static boolean spend(List<Window> windows, Map<Long, Long> used, int limitMinutes, ZonedDateTime now, long ms) {
        return Allowance.add(Allowance.running(windows, now), used, limitMinutes * MIN, ms);
    }

    @Test
    public void outsideItsTimesNothingIsOpen() {
        Map<Long, Long> used = new HashMap<>();
        for (ZonedDateTime t : Arrays.asList(at(MON, 18, 59, 59), at(MON, 22, 15), at(MON, 12, 0), at(TUE, 3, 0))) {
            Allowance.State s = state(evening(), used, 20, t);
            assertFalse(s.open);
            assertEquals(-1, s.blockedUntil);
            assertEquals(-1, s.openUntil);
            assertTrue(Allowance.running(evening(), t).isEmpty());
            // Time on the apps outside the times is not counted anywhere.
            assertFalse(spend(evening(), used, 20, t, 5 * MIN));
        }
        assertTrue(used.isEmpty());
    }

    @Test
    public void aTimeOpensWithTheFullAllowance() {
        Allowance.State s = state(evening(), null, 20, at(MON, 19, 0));
        assertTrue(s.open);
        assertEquals(-1, s.blockedUntil);
        assertEquals(20 * MIN, s.leftMs);
        assertEquals(ms(MON, 22, 15), s.leftUntil);
        assertEquals(ms(MON, 22, 15), s.openUntil);
    }

    @Test
    public void timeSpentIsTakenOffAndTheLastOfItBlocksUntilTheTimeEnds() {
        Map<Long, Long> used = new HashMap<>();
        assertFalse(spend(evening(), used, 20, at(MON, 19, 5), 5 * MIN));
        assertEquals(15 * MIN, state(evening(), used, 20, at(MON, 19, 30)).leftMs);
        assertFalse(spend(evening(), used, 20, at(MON, 20, 0), 15 * MIN - 1));
        Allowance.State nearly = state(evening(), used, 20, at(MON, 20, 0));
        assertEquals(1, nearly.leftMs);
        assertEquals(-1, nearly.blockedUntil);
        // The last millisecond: from here it blocks, until 22:15.
        assertTrue(spend(evening(), used, 20, at(MON, 20, 0), 1));
        Allowance.State out = state(evening(), used, 20, at(MON, 20, 0, 30));
        assertTrue(out.open);
        assertEquals(0, out.leftMs);
        assertEquals(ms(MON, 22, 15), out.blockedUntil);
        // More time is not counted past the allowance, and it does not "run out" twice.
        assertFalse(spend(evening(), used, 20, at(MON, 21, 0), 10 * MIN));
        assertEquals(1, used.size());
        assertEquals(20 * MIN, (long) used.values().iterator().next());
        assertEquals(ms(MON, 22, 15), state(evening(), used, 20, at(MON, 22, 14, 59)).blockedUntil);
        // 22:15: over.
        assertFalse(state(evening(), used, 20, at(MON, 22, 15)).open);
    }

    @Test
    public void oneLongStretchCanNotGoPastTheAllowance() {
        Map<Long, Long> used = new HashMap<>();
        assertTrue(spend(evening(), used, 20, at(MON, 19, 5), 45 * MIN));
        assertEquals(20 * MIN, (long) used.values().iterator().next());
    }

    @Test
    public void theNextDayStartsFresh() {
        Map<Long, Long> used = new HashMap<>();
        assertTrue(spend(evening(), used, 20, at(MON, 19, 5), 20 * MIN));
        assertEquals(ms(MON, 22, 15), state(evening(), used, 20, at(MON, 21, 0)).blockedUntil);
        Allowance.State tuesday = state(evening(), used, 20, at(TUE, 19, 0));
        assertEquals(-1, tuesday.blockedUntil);
        assertEquals(20 * MIN, tuesday.leftMs);
        assertNotEquals(Allowance.running(evening(), at(MON, 19, 0)).get(0).key, Allowance.running(evening(), at(TUE, 19, 0)).get(0).key);
    }

    @Test
    public void theKeyStaysTheSameForTheWholeOfATime() {
        long first = Allowance.running(evening(), at(MON, 19, 0)).get(0).key;
        for (int minute = 0; minute < 195; minute++) {
            List<Allowance.Run> runs = Allowance.running(evening(), at(MON, 19, minute, 59));
            assertEquals(1, runs.size());
            assertEquals(first, runs.get(0).key);
            assertEquals(ms(MON, 22, 15), runs.get(0).endsAt);
        }
    }

    @Test
    public void timesBackToBackEachHaveTheirOwnAllowance() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(ScheduleMath.ALL_DAYS, m(19, 0), m(20, 30)));
        w.add(new Window(ScheduleMath.ALL_DAYS, m(20, 30), m(22, 15)));
        Map<Long, Long> used = new HashMap<>();
        assertTrue(spend(w, used, 15, at(MON, 19, 10), 15 * MIN));
        assertEquals(ms(MON, 20, 30), state(w, used, 15, at(MON, 20, 29, 59)).blockedUntil);
        // 20:30: the second time opens with its own 15 minutes; the first one's block is over.
        Allowance.State second = state(w, used, 15, at(MON, 20, 30));
        assertEquals(-1, second.blockedUntil);
        assertEquals(15 * MIN, second.leftMs);
        assertEquals(ms(MON, 22, 15), second.leftUntil);
        // What is left of the first is not carried into the second.
        Map<Long, Long> light = new HashMap<>();
        spend(w, light, 15, at(MON, 19, 10), 2 * MIN);
        assertEquals(15 * MIN, state(w, light, 15, at(MON, 20, 30)).leftMs);
    }

    @Test
    public void aNightTimeKeepsItsAllowanceAcrossMidnight() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(1 << MON, m(22, 0), m(2, 0)));
        Map<Long, Long> used = new HashMap<>();
        spend(w, used, 30, at(MON, 23, 0), 10 * MIN);
        long before = Allowance.running(w, at(MON, 23, 59, 59)).get(0).key;
        long after = Allowance.running(w, at(TUE, 0, 0)).get(0).key;
        assertEquals(before, after);
        Allowance.State s = state(w, used, 30, at(TUE, 1, 0));
        assertEquals(20 * MIN, s.leftMs);
        assertEquals(ms(TUE, 2, 0), s.leftUntil);
        assertTrue(spend(w, used, 30, at(TUE, 1, 0), 20 * MIN));
        assertEquals(ms(TUE, 2, 0), state(w, used, 30, at(TUE, 1, 30)).blockedUntil);
        assertFalse(state(w, used, 30, at(TUE, 2, 0)).open);
        // Tuesday night is not on.
        assertFalse(state(w, used, 30, at(TUE, 23, 0)).open);
    }

    @Test
    public void aTimeOf24HoursIsOneAllowancePerDay() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(ScheduleMath.ALL_DAYS, m(6, 0), m(6, 0)));
        Map<Long, Long> used = new HashMap<>();
        spend(w, used, 60, at(MON, 9, 0), 40 * MIN);
        // Before 06:00 on Tuesday it is still Monday's.
        assertEquals(20 * MIN, state(w, used, 60, at(TUE, 5, 59)).leftMs);
        assertEquals(ms(TUE, 6, 0), state(w, used, 60, at(TUE, 5, 59)).leftUntil);
        Allowance.State next = state(w, used, 60, at(TUE, 6, 0));
        assertEquals(60 * MIN, next.leftMs);
        assertEquals(ms(WED, 6, 0), next.leftUntil);
    }

    @Test
    public void whereTwoTimesOverlapTimeCountsInBothAndEitherCanBlock() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(ScheduleMath.ALL_DAYS, m(19, 0), m(21, 0)));
        w.add(new Window(ScheduleMath.ALL_DAYS, m(20, 0), m(22, 0)));
        Map<Long, Long> used = new HashMap<>();
        // 10 minutes before the second opens: only the first has them.
        spend(w, used, 15, at(MON, 19, 30), 10 * MIN);
        Allowance.State both = state(w, used, 15, at(MON, 20, 0));
        assertEquals(5 * MIN, both.leftMs);
        assertEquals(ms(MON, 21, 0), both.leftUntil);
        assertEquals(ms(MON, 22, 0), both.openUntil);
        // 5 more, with both running: the first is used up and blocks until its end, the second has 10 left.
        assertTrue(spend(w, used, 15, at(MON, 20, 10), 5 * MIN));
        assertEquals(ms(MON, 21, 0), state(w, used, 15, at(MON, 20, 30)).blockedUntil);
        Allowance.State late = state(w, used, 15, at(MON, 21, 0));
        assertEquals(-1, late.blockedUntil);
        assertEquals(10 * MIN, late.leftMs);
        assertEquals(ms(MON, 22, 0), late.leftUntil);
    }

    @Test
    public void twoTimesThatStartTogetherCountOnce() {
        List<Window> w = new ArrayList<>();
        w.add(new Window(ScheduleMath.ALL_DAYS, m(19, 0), m(20, 0)));
        w.add(new Window(ScheduleMath.ALL_DAYS, m(19, 0), m(22, 0)));
        Map<Long, Long> used = new HashMap<>();
        spend(w, used, 20, at(MON, 19, 10), 6 * MIN);
        assertEquals(1, used.size());
        assertEquals(6 * MIN, (long) used.values().iterator().next());
        assertEquals(14 * MIN, state(w, used, 20, at(MON, 19, 30)).leftMs);
        // The 14 minutes can be spent until the later of the two ends, in whatever order the times are listed.
        assertEquals(ms(MON, 22, 0), state(w, used, 20, at(MON, 19, 30)).leftUntil);
        java.util.Collections.reverse(w);
        assertEquals(ms(MON, 22, 0), state(w, used, 20, at(MON, 19, 30)).leftUntil);
        assertTrue(spend(w, used, 20, at(MON, 19, 30), 14 * MIN));
        // Used up in both: blocked until the later end.
        assertEquals(ms(MON, 22, 0), state(w, used, 20, at(MON, 19, 45)).blockedUntil);
    }

    @Test
    public void onlyTheDaysOfATimeCount() {
        List<Window> w = new ArrayList<>();
        w.add(new Window((1 << MON) | (1 << WED), m(12, 0), m(13, 0)));
        assertTrue(state(w, null, 10, at(MON, 12, 30)).open);
        assertFalse(state(w, null, 10, at(TUE, 12, 30)).open);
        assertTrue(state(w, null, 10, at(WED, 12, 30)).open);
    }

    @Test
    public void whatWasUsedLongAgoIsDropped() {
        Map<Long, Long> used = new HashMap<>();
        long today = at(WED, 12, 0).toLocalDate().toEpochDay();
        for (int back = -4; back <= 4; back++) {
            used.put(Allowance.key(today + back, m(19, 0)), 5 * MIN);
        }
        assertTrue(Allowance.prune(used, today));
        assertEquals(2 * Allowance.KEEP_DAYS + 1, used.size());
        for (long key : used.keySet()) {
            assertTrue(Math.abs(Allowance.dayOf(key) - today) <= Allowance.KEEP_DAYS);
        }
        assertFalse(Allowance.prune(used, today));
        // Yesterday's night time, still running this morning, is kept.
        assertTrue(used.containsKey(Allowance.key(today - 1, m(19, 0))));
    }

    @Test
    public void aTimeRunsExactlyWhenTheBlockingRulesSayItDoes() {
        Random r = new Random(7);
        int running = 0;
        for (int i = 0; i < 200_000; i++) {
            int days = r.nextInt(128);
            int start = r.nextInt(1440);
            int end = r.nextInt(4) == 0 ? start : r.nextInt(1440);
            int day = r.nextInt(7);
            int minute = r.nextInt(1440);
            int left = ScheduleMath.remainingMinutes(days, start, end, day, minute);
            int ago = ScheduleMath.startedDaysAgo(days, start, end, day, minute);
            assertEquals(left >= 0, ago >= 0);
            if (ago < 0) {
                continue;
            }
            running++;
            // The day it says the time started is one of the time's days, and the start is not in the future.
            int startDay = (day + 7 - ago) % 7;
            assertTrue((days & (1 << startDay)) != 0);
            int since = ago * 1440 + minute - start;
            assertTrue(since >= 0);
            assertEquals(ScheduleMath.durationMinutes(start, end), since + left);
        }
        assertTrue(running > 20_000);
    }

    @Test
    public void aRunEndsWhenItsTimeDoesAndStartsOnTheDayItSays() {
        Random r = new Random(11);
        for (int i = 0; i < 20_000; i++) {
            List<Window> w = new ArrayList<>();
            int start = r.nextInt(1440);
            int end = r.nextInt(5) == 0 ? start : r.nextInt(1440);
            w.add(new Window(1 + r.nextInt(127), start, end));
            ZonedDateTime now = at(r.nextInt(14), r.nextInt(24), r.nextInt(60), r.nextInt(60));
            List<Allowance.Run> runs = Allowance.running(w, now);
            int left = w.get(0).remainingMinutes(now.getDayOfWeek().getValue() - 1, now.getHour() * 60 + now.getMinute());
            assertEquals(left >= 0, runs.size() == 1);
            if (runs.isEmpty()) {
                continue;
            }
            Allowance.Run run = runs.get(0);
            long nowMs = now.toInstant().toEpochMilli();
            assertTrue(run.endsAt > nowMs);
            long startMs = run.endsAt - ScheduleMath.durationMinutes(start, end) * MIN;
            assertTrue(startMs <= nowMs);
            // The key names the day and the minute the time started.
            ZonedDateTime started = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(startMs), ZONE);
            assertEquals(Allowance.key(started.toLocalDate().toEpochDay(), start), run.key);
            assertEquals(start, started.getHour() * 60 + started.getMinute());
            // A second before it ends it is the same run; at its end it is over or another one.
            ZonedDateTime last = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(run.endsAt - 1000), ZONE);
            assertEquals(run.key, Allowance.running(w, last).get(0).key);
            ZonedDateTime over = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(run.endsAt), ZONE);
            List<Allowance.Run> then = Allowance.running(w, over);
            assertTrue(then.isEmpty() || then.get(0).key != run.key);
        }
    }

    @Test
    public void aWholeEveningInSmallSteps() {
        // The watcher adds a little at a time: 600 ms looks for 25 minutes on a 20-minute allowance.
        Map<Long, Long> used = new HashMap<>();
        ZonedDateTime t = at(MON, 19, 30);
        long spent = 0;
        boolean ranOut = false;
        int ranOutAt = -1;
        for (int i = 0; i < 2500; i++) {
            ZonedDateTime now = t.plusNanos(i * 600_000_000L);
            Allowance.State before = state(evening(), used, 20, now);
            if (before.blockedUntil >= 0) {
                break;
            }
            boolean out = spend(evening(), used, 20, now, 600);
            spent += 600;
            if (out) {
                assertFalse(ranOut);
                ranOut = true;
                ranOutAt = i;
            }
        }
        assertTrue(ranOut);
        assertEquals(20 * MIN, spent);
        assertEquals(1999, ranOutAt);
        assertEquals(ms(MON, 22, 15), state(evening(), used, 20, at(MON, 20, 0)).blockedUntil);
    }

    /** One time of a schedule on one day, worked out the long way: from when to when, and what was used in it. */
    private static final class Stretch {
        final long start;
        final long end;
        long used;

        Stretch(long start, long end) {
            this.start = start;
            this.end = end;
        }
    }

    /**
     * The same rules written a second time, with no keys and no "which day did it start": every time of every day is
     * laid out as a stretch on the clock, and each keeps its own count. Random schedules and random evenings must come
     * out the same in both.
     */
    @Test
    public void aSecondWayOfWorkingItOutAgrees() {
        Random r = new Random(2026);
        int blockedMoments = 0;
        int openMoments = 0;
        int overlapping = 0;
        for (int round = 0; round < 400; round++) {
            List<Window> windows = new ArrayList<>();
            int n = 1 + r.nextInt(3);
            for (int i = 0; i < n; i++) {
                int start = r.nextInt(48) * 30;
                int length = r.nextInt(6) == 0 ? 1440 : 30 + r.nextInt(20) * 30;
                windows.add(new Window(1 + r.nextInt(127), start, (start + length) % 1440));
            }
            if (r.nextInt(8) == 0) {
                // Two times that start together.
                Window first = windows.get(0);
                windows.add(new Window(first.days, first.start, (first.start + 60 + r.nextInt(5) * 60) % 1440));
            }
            int limit = 1 + r.nextInt(40);
            long limitMs = limit * MIN;

            List<Stretch> stretches = new ArrayList<>();
            for (int day = -2; day <= 6; day++) {
                ZonedDateTime midnight = at(day, 0, 0);
                int dayIndex = midnight.getDayOfWeek().getValue() - 1;
                for (Window w : windows) {
                    if ((w.days & (1 << dayIndex)) != 0) {
                        long start = midnight.plusMinutes(w.start).toInstant().toEpochMilli();
                        stretches.add(new Stretch(start, start + ScheduleMath.durationMinutes(w.start, w.end) * MIN));
                    }
                }
            }

            Map<Long, Long> used = new HashMap<>();
            boolean using = false;
            long stepMs = 30_000;
            ZonedDateTime t = at(0, 0, 0);
            for (int step = 0; step < 5 * 24 * 120; step++, t = t.plusSeconds(30)) {
                long now = t.toInstant().toEpochMilli();
                if (r.nextInt(40) == 0) {
                    using = !using;
                }
                // The long way.
                boolean open = false;
                long blockedUntil = -1;
                long openUntil = -1;
                long left = Long.MAX_VALUE;
                long leftUntil = -1;
                int running = 0;
                for (Stretch s : stretches) {
                    if (s.start <= now && now < s.end) {
                        open = true;
                        running++;
                        openUntil = Math.max(openUntil, s.end);
                        long l = limitMs - s.used;
                        if (l <= 0) {
                            blockedUntil = Math.max(blockedUntil, s.end);
                        }
                        if (l < left || (l == left && s.end > leftUntil)) {
                            left = l;
                            leftUntil = s.end;
                        }
                    }
                }
                Allowance.State got = state(windows, used, limit, t);
                String where = "round " + round + " at " + t;
                assertEquals(where, open, got.open);
                assertEquals(where, blockedUntil, got.blockedUntil);
                assertEquals(where, openUntil, got.openUntil);
                if (open) {
                    assertEquals(where, left, got.leftMs);
                    assertEquals(where, leftUntil, got.leftUntil);
                    openMoments++;
                }
                if (running > 1) {
                    overlapping++;
                }
                if (blockedUntil >= 0) {
                    blockedMoments++;
                    continue;
                }
                if (using && open) {
                    // Not blocked: the next 30 seconds on the apps count in every running time.
                    boolean ranOut = false;
                    for (Stretch s : stretches) {
                        if (s.start <= now && now < s.end && s.used < limitMs) {
                            s.used = Math.min(limitMs, s.used + stepMs);
                            ranOut |= s.used >= limitMs;
                        }
                    }
                    assertEquals(where, ranOut, spend(windows, used, limit, t, stepMs));
                }
            }
        }
        assertTrue("the random evenings reached the allowance often: " + blockedMoments, blockedMoments > 50_000);
        assertTrue("and had minutes left often: " + openMoments, openMoments > 500_000);
        assertTrue("and had two times running at once: " + overlapping, overlapping > 50_000);
    }
}
