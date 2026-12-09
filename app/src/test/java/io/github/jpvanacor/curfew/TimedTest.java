package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/** The rules of the timed apps (Timed): a session and its block, and what counts at once and what waits a day. */
public class TimedTest {
    private static final long MIN = Timed.MINUTE;
    private static final long HOUR = 60 * MIN;
    private static final long DAY = 24 * HOUR;
    /** Wed 9 December 2026, 09:00 UTC. The phone has been on for 5 hours. */
    private static final long WALL = 1_796_806_800_000L;
    private static final long UP = 5 * HOUR;

    /** A moment that many milliseconds after the start, with nothing odd: both clocks moved together. */
    private static Timed.Stamp at(long ms) {
        return new Timed.Stamp(WALL + ms, UP + ms, 7);
    }

    private static Set<String> set(String... apps) {
        return new TreeSet<>(Arrays.asList(apps));
    }

    /** Rules that are on since the start, with these apps. */
    private static Timed.Rules on(String... apps) {
        Timed.Rules r = new Timed.Rules();
        Timed.change(r, true, 30, 120, set(apps), at(0));
        return r;
    }

    // ---- the clocks ----

    @Test
    public void timeIsCountedByTheClockSinceThePhoneWasSwitchedOn() {
        Timed.Stamp then = at(0);
        assertEquals(10 * MIN, Timed.since(then, at(10 * MIN)));
        // The date was set three hours ahead, or a day back: nothing changes.
        assertEquals(10 * MIN, Timed.since(then, new Timed.Stamp(WALL + 3 * HOUR, UP + 10 * MIN, 7)));
        assertEquals(10 * MIN, Timed.since(then, new Timed.Stamp(WALL - DAY, UP + 10 * MIN, 7)));
        assertEquals(0, Timed.since(then, then));
    }

    @Test
    public void afterARestartTheDateAndTimeAreUsed() {
        Timed.Stamp then = at(0);
        // Restarted: the count of switchings-on went up and the clock since then started again.
        assertEquals(40 * MIN, Timed.since(then, new Timed.Stamp(WALL + 40 * MIN, 2 * MIN, 8)));
        // Long after the restart that clock has passed the old number: still the date and time.
        assertEquals(9 * HOUR, Timed.since(then, new Timed.Stamp(WALL + 9 * HOUR, UP + HOUR, 8)));
        // A phone that doesn't count its switchings-on: a clock that went back means a restart.
        Timed.Stamp unknown = new Timed.Stamp(WALL, UP, -1);
        assertEquals(40 * MIN, Timed.since(unknown, new Timed.Stamp(WALL + 40 * MIN, 2 * MIN, -1)));
        assertEquals(10 * MIN, Timed.since(unknown, new Timed.Stamp(WALL + 5 * HOUR, UP + 10 * MIN, -1)));
        // Never negative, whatever the date says.
        assertEquals(0, Timed.since(then, new Timed.Stamp(WALL - HOUR, 2 * MIN, 8)));
    }

    // ---- a session ----

    @Test
    public void aSessionRunsOnTheClockAndThenBlocks() {
        Timed.Rules r = on("a");
        assertEquals(Timed.FREE, Timed.state(null, at(0)).phase);
        Timed.Session s = Timed.start(r, 20, at(0));
        assertEquals(20, s.minutes);
        assertEquals(120, s.block);

        Timed.State st = Timed.state(s, at(0));
        assertEquals(Timed.OPEN, st.phase);
        assertEquals(20 * MIN, st.openLeft);
        assertEquals(140 * MIN, st.freeIn);

        st = Timed.state(s, at(20 * MIN - 1));
        assertEquals(Timed.OPEN, st.phase);
        assertEquals(1, st.openLeft);

        st = Timed.state(s, at(20 * MIN));
        assertEquals("the minute the time is over, it blocks", Timed.BLOCKED, st.phase);
        assertEquals(0, st.openLeft);
        assertEquals(120 * MIN, st.freeIn);

        st = Timed.state(s, at(140 * MIN - 1));
        assertEquals(Timed.BLOCKED, st.phase);
        assertEquals(1, st.freeIn);

        st = Timed.state(s, at(140 * MIN));
        assertEquals("two hours later it is free", Timed.FREE, st.phase);
        assertEquals(0, st.freeIn);
        assertEquals(Timed.FREE, Timed.state(s, at(3 * DAY)).phase);
    }

    @Test
    public void changingTheDateDoesNotEndASessionOrABlock() {
        Timed.Session s = Timed.start(on("a"), 20, at(0));
        // 30 minutes in, the date is set a day ahead: still blocked, with 110 minutes to go.
        Timed.State st = Timed.state(s, new Timed.Stamp(WALL + DAY, UP + 30 * MIN, 7));
        assertEquals(Timed.BLOCKED, st.phase);
        assertEquals(110 * MIN, st.freeIn);
        // 10 minutes in, the date is set back a day: the session is not made longer.
        st = Timed.state(s, new Timed.Stamp(WALL - DAY, UP + 10 * MIN, 7));
        assertEquals(Timed.OPEN, st.phase);
        assertEquals(10 * MIN, st.openLeft);
        // The phone is restarted 30 minutes in: the block goes on by date and time.
        st = Timed.state(s, new Timed.Stamp(WALL + 30 * MIN, MIN, 8));
        assertEquals(Timed.BLOCKED, st.phase);
        assertEquals(110 * MIN, st.freeIn);
    }

    @Test
    public void theAnswerIsAtMostTheLimitAndTheBlockIsTheOneSetThen() {
        Timed.Rules r = on("a");
        assertEquals(30, Timed.start(r, 45, at(0)).minutes);
        assertEquals(30, Timed.start(r, 30, at(0)).minutes);
        assertEquals(1, Timed.start(r, 0, at(0)).minutes);
        assertEquals(1, Timed.start(r, -5, at(0)).minutes);
        Timed.Session s = Timed.start(r, 10, at(0));
        // The block is made longer while the session runs: this session keeps the block it started with.
        Timed.change(r, true, 30, 240, set("a"), at(MIN));
        assertEquals(240, r.block);
        assertEquals(120, s.block);
        assertEquals(240, Timed.start(r, 10, at(5 * HOUR)).block);
    }

    @Test
    public void theQuestionOffersTheStepsUpToTheLimit() {
        assertArrayEquals(new int[]{5, 10, 15, 20, 30}, Timed.choices(30));
        assertArrayEquals(new int[]{5, 10, 15, 20, 30, 45}, Timed.choices(45));
        assertArrayEquals(new int[]{5, 10, 15, 20, 25}, Timed.choices(25));
        assertArrayEquals(new int[]{5, 7}, Timed.choices(7));
        assertArrayEquals(new int[]{5}, Timed.choices(5));
        assertArrayEquals(new int[]{3}, Timed.choices(3));
        assertArrayEquals(new int[]{1}, Timed.choices(1));
        assertArrayEquals(new int[]{1}, Timed.choices(0));
        assertArrayEquals(new int[]{5, 10, 15, 20, 30, 45, 60, 90, 120, 180}, Timed.choices(180));
    }

    // ---- the rules: what counts at once, what waits a day ----

    @Test
    public void whileItIsOffEverythingIsTakenAsTyped() {
        Timed.Rules r = new Timed.Rules();
        assertFalse(r.on);
        assertEquals(30, r.limit);
        assertEquals(120, r.block);
        Timed.change(r, false, 45, 60, set("a", "b"), at(0));
        assertFalse(r.on);
        assertFalse(r.watching());
        assertEquals(45, r.limit);
        assertEquals(60, r.block);
        assertEquals(set("a", "b"), r.apps.keySet());
        // Easier, a minute later, still off: at once.
        Timed.change(r, false, 90, 10, set("b"), at(MIN));
        assertEquals(90, r.limit);
        assertEquals(10, r.block);
        assertEquals(set("b"), r.apps.keySet());
        assertEquals(0, r.limitNext);
        assertEquals(0, r.blockNext);
        // Out of range is brought into range.
        Timed.change(r, false, 999, 1, set("b"), at(2 * MIN));
        assertEquals(Timed.MAX_LIMIT, r.limit);
        assertEquals(Timed.MIN_BLOCK, r.block);
        Timed.change(r, false, 0, 9999, set("b"), at(3 * MIN));
        assertEquals(1, r.limit);
        assertEquals(Timed.MAX_BLOCK, r.block);
        // Switched on with no app: on, but nothing is watched.
        Timed.change(r, true, 30, 120, set(), at(4 * MIN));
        assertTrue(r.on);
        assertFalse(r.watching());
    }

    @Test
    public void stricterRulesCountAtOnce() {
        Timed.Rules r = on("a");
        assertTrue(r.watching());
        Timed.change(r, true, 20, 180, set("a", "b"), at(HOUR));
        assertEquals(20, r.limit);
        assertEquals(180, r.block);
        assertEquals(set("a", "b"), r.apps.keySet());
        assertEquals(0, r.limitNext);
        assertEquals(0, r.blockNext);
        assertNull(r.offAsked);
        assertNull(r.apps.get("b").leaving);
    }

    @Test
    public void aHigherLimitWaitsADay() {
        Timed.Rules r = on("a");
        Timed.change(r, true, 45, 120, set("a"), at(HOUR));
        assertEquals("the limit in use has not moved", 30, r.limit);
        assertEquals(45, r.limitNext);
        assertEquals(45, r.wantedLimit());
        assertEquals(DAY, Timed.waitLeft(r.limitAsked, at(HOUR)));
        assertFalse(Timed.settle(r, at(HOUR + DAY - 1)));
        assertEquals(30, r.limit);
        assertEquals(30, Timed.start(r, 45, at(HOUR + DAY - 1)).minutes);
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertEquals(45, r.limit);
        assertEquals(0, r.limitNext);
        assertNull(r.limitAsked);
        assertFalse("nothing more to do", Timed.settle(r, at(HOUR + DAY + 1)));
    }

    @Test
    public void aShorterBlockWaitsADay() {
        Timed.Rules r = on("a");
        Timed.change(r, true, 30, 60, set("a"), at(HOUR));
        assertEquals(120, r.block);
        assertEquals(60, r.blockNext);
        assertEquals(60, r.wantedBlock());
        assertEquals(120, Timed.start(r, 10, at(2 * HOUR)).block);
        assertFalse(Timed.settle(r, at(HOUR + DAY - 1)));
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertEquals(60, r.block);
        assertEquals(0, r.blockNext);
    }

    @Test
    public void takingAnAppOffTheListWaitsADay() {
        Timed.Rules r = on("a", "b");
        Timed.change(r, true, 30, 120, set("a"), at(HOUR));
        assertEquals("b is still on the list", set("a", "b"), r.apps.keySet());
        assertNotNull(r.apps.get("b").leaving);
        assertEquals(set("a"), r.wantedApps());
        assertFalse(Timed.settle(r, at(HOUR + DAY - 1)));
        assertTrue(r.apps.containsKey("b"));
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertEquals(set("a"), r.apps.keySet());
    }

    @Test
    public void switchingOffWaitsADay() {
        Timed.Rules r = on("a");
        Timed.change(r, false, 30, 120, set("a"), at(HOUR));
        assertTrue("still on", r.on);
        assertTrue(r.watching());
        assertFalse(r.wantedOn());
        assertNotNull(r.offAsked);
        assertFalse(Timed.settle(r, at(HOUR + DAY - 1)));
        assertTrue(r.on);
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertFalse(r.on);
        assertNull(r.offAsked);
        assertEquals("the list is kept for the next time", set("a"), r.apps.keySet());
    }

    @Test
    public void askingAgainDoesNotStartTheDayAgain() {
        Timed.Rules r = on("a", "b");
        Timed.change(r, false, 60, 60, set("a"), at(HOUR));
        // Saved again 10 hours later with the same wishes, and with wishes that are less easy.
        Timed.change(r, false, 60, 60, set("a"), at(11 * HOUR));
        Timed.change(r, false, 45, 90, set("a"), at(12 * HOUR));
        assertEquals(45, r.limitNext);
        assertEquals(90, r.blockNext);
        assertEquals(DAY - 11 * HOUR, Timed.waitLeft(r.limitAsked, at(12 * HOUR)));
        assertEquals(DAY - 11 * HOUR, Timed.waitLeft(r.blockAsked, at(12 * HOUR)));
        assertEquals(DAY - 11 * HOUR, Timed.waitLeft(r.offAsked, at(12 * HOUR)));
        assertEquals(DAY - 11 * HOUR, Timed.waitLeft(r.apps.get("b").leaving, at(12 * HOUR)));
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertFalse(r.on);
        assertEquals(45, r.limit);
        assertEquals(90, r.block);
        assertEquals(set("a"), r.apps.keySet());
    }

    @Test
    public void askingForMoreStartsTheDayAgain() {
        Timed.Rules r = on("a");
        Timed.change(r, true, 45, 90, set("a"), at(HOUR));
        // 10 hours later: even more minutes, an even shorter block.
        Timed.change(r, true, 60, 30, set("a"), at(11 * HOUR));
        assertEquals(60, r.limitNext);
        assertEquals(30, r.blockNext);
        assertEquals(DAY, Timed.waitLeft(r.limitAsked, at(11 * HOUR)));
        assertEquals(DAY, Timed.waitLeft(r.blockAsked, at(11 * HOUR)));
        assertFalse("the first wish's day is over, but it was replaced", Timed.settle(r, at(HOUR + DAY)));
        assertEquals(30, r.limit);
        assertEquals(120, r.block);
        assertTrue(Timed.settle(r, at(11 * HOUR + DAY)));
        assertEquals(60, r.limit);
        assertEquals(30, r.block);
    }

    @Test
    public void anEasierRuleThatIsWaitingCanBeTakenBack() {
        Timed.Rules r = on("a", "b");
        Timed.change(r, false, 60, 30, set("a"), at(HOUR));
        // Everything back as it was.
        Timed.change(r, true, 30, 120, set("a", "b"), at(2 * HOUR));
        assertNull(r.offAsked);
        assertEquals(0, r.limitNext);
        assertNull(r.limitAsked);
        assertEquals(0, r.blockNext);
        assertNull(r.blockAsked);
        assertNull(r.apps.get("b").leaving);
        assertFalse(Timed.settle(r, at(3 * DAY)));
        assertTrue(r.on);
        assertEquals(30, r.limit);
        assertEquals(120, r.block);
        assertEquals(set("a", "b"), r.apps.keySet());
        // Asked for again afterwards: a new day, from then.
        Timed.change(r, true, 60, 120, set("a", "b"), at(3 * DAY));
        assertEquals(DAY, Timed.waitLeft(r.limitAsked, at(3 * DAY)));
    }

    @Test
    public void aStricterRuleDropsTheEasierOneThatWasWaiting() {
        Timed.Rules r = on("a");
        Timed.change(r, true, 60, 30, set("a"), at(HOUR));
        Timed.change(r, true, 20, 180, set("a"), at(2 * HOUR));
        assertEquals(20, r.limit);
        assertEquals(180, r.block);
        assertEquals(0, r.limitNext);
        assertEquals(0, r.blockNext);
        assertFalse(Timed.settle(r, at(3 * DAY)));
        assertEquals(20, r.limit);
        assertEquals(180, r.block);
    }

    @Test
    public void loweringAndRaisingBackIsNotAShortcut() {
        Timed.Rules r = on("a");
        Timed.change(r, true, 10, 240, set("a"), at(HOUR));
        // A minute later he wants the old numbers back: they wait a day like any easier rule.
        Timed.change(r, true, 30, 120, set("a"), at(HOUR + MIN));
        assertEquals(10, r.limit);
        assertEquals(240, r.block);
        assertEquals(30, r.limitNext);
        assertEquals(120, r.blockNext);
        assertFalse(Timed.settle(r, at(HOUR + MIN + DAY - 1)));
        assertTrue(Timed.settle(r, at(HOUR + MIN + DAY)));
        assertEquals(30, r.limit);
        assertEquals(120, r.block);
    }

    @Test
    public void anAppJustAddedCanBeTakenOffAtOnce() {
        Timed.Rules r = on("a");
        // The list was switched on a moment ago: every app is "just added".
        Timed.change(r, true, 30, 120, set(), at(9 * MIN));
        assertTrue("within ten minutes of switching on", r.apps.isEmpty());

        r = on("a");
        Timed.change(r, true, 30, 120, set("a", "bank"), at(HOUR));
        Timed.change(r, true, 30, 120, set("a"), at(HOUR + 10 * MIN - 1));
        assertEquals("the slip is gone at once", set("a"), r.apps.keySet());

        Timed.change(r, true, 30, 120, set("a", "bank"), at(2 * HOUR));
        Timed.change(r, true, 30, 120, set("a"), at(2 * HOUR + 10 * MIN));
        assertEquals("ten minutes later it waits a day", set("a", "bank"), r.apps.keySet());
        assertNotNull(r.apps.get("bank").leaving);
        // "a" has been there since the start: taking it off waits, whatever was added a moment ago.
        Timed.change(r, true, 30, 120, set("new"), at(3 * HOUR));
        assertEquals(set("a", "bank", "new"), r.apps.keySet());
        assertNotNull(r.apps.get("a").leaving);
    }

    @Test
    public void tickingAnAppAgainDoesNotMakeItNew() {
        Timed.Rules r = on("a");
        // Off the list and on again an hour in: it is not "just added", so it can't be dropped at once after that.
        Timed.change(r, true, 30, 120, set(), at(HOUR));
        Timed.change(r, true, 30, 120, set("a"), at(HOUR + MIN));
        assertNull(r.apps.get("a").leaving);
        Timed.change(r, true, 30, 120, set(), at(HOUR + 2 * MIN));
        assertTrue(r.apps.containsKey("a"));
        assertEquals(DAY, Timed.waitLeft(r.apps.get("a").leaving, at(HOUR + 2 * MIN)));
    }

    @Test
    public void theSwitchJustTurnedOnCanBeTurnedOffAtOnce() {
        Timed.Rules r = on("a");
        Timed.change(r, false, 30, 120, set("a"), at(10 * MIN - 1));
        assertFalse(r.on);
        assertNull(r.offAsked);
        // Ten minutes after switching on, it waits a day.
        r = on("a");
        Timed.change(r, false, 30, 120, set("a"), at(10 * MIN));
        assertTrue(r.on);
        assertNotNull(r.offAsked);
        // Off and on again does not buy a new ten minutes for the rules that were waiting: off takes its day first.
        Timed.change(r, true, 30, 120, set("a"), at(11 * MIN));
        Timed.change(r, false, 30, 120, set("a"), at(12 * MIN));
        assertTrue(r.on);
        assertEquals(DAY, Timed.waitLeft(r.offAsked, at(12 * MIN)));
    }

    @Test
    public void whenItGoesOffWhateverWasWaitingCounts() {
        Timed.Rules r = on("a", "b");
        Timed.change(r, false, 60, 30, set("a"), at(HOUR));
        Timed.change(r, false, 90, 10, set("a"), at(20 * HOUR));
        // The switch's day is over first: it is off, and nothing is held any more.
        assertTrue(Timed.settle(r, at(HOUR + DAY)));
        assertFalse(r.on);
        assertEquals(90, r.limit);
        assertEquals(10, r.block);
        assertEquals(set("a"), r.apps.keySet());
        assertNull(r.onSince);
    }

    @Test
    public void theScreenAsksBeforeSavingWhatCannotBeTakenBack() {
        Timed.Rules off = new Timed.Rules();
        assertTrue("switching on", Timed.binds(off, true, 30, 120));
        assertFalse("still off", Timed.binds(off, false, 5, 600));
        Timed.Rules r = on("a");
        assertFalse("nothing changes", Timed.binds(r, true, 30, 120));
        assertTrue("fewer minutes", Timed.binds(r, true, 29, 120));
        assertTrue("a longer block", Timed.binds(r, true, 30, 121));
        assertFalse("easier: it waits anyway", Timed.binds(r, true, 60, 60));
        assertFalse("switching off: it waits anyway", Timed.binds(r, false, 10, 600));
        Timed.change(r, false, 30, 120, set("a"), at(HOUR));
        assertTrue("keeping it on after all", Timed.binds(r, true, 30, 120));
        // Typed out of range: judged by what would be saved.
        assertFalse(Timed.binds(on("a"), true, 30, 120));
        Timed.Rules top = new Timed.Rules();
        Timed.change(top, true, Timed.MAX_LIMIT, Timed.MAX_BLOCK, set("a"), at(0));
        assertFalse(Timed.binds(top, true, 999, 9999));
    }

    @Test
    public void aDateSetAheadDoesNotBringARuleForward() {
        Timed.Rules r = on("a");
        Timed.change(r, false, 60, 30, set(), at(HOUR));
        // An hour later the date is set two days ahead.
        Timed.Stamp cheat = new Timed.Stamp(WALL + 2 * DAY, UP + 2 * HOUR, 7);
        assertFalse(Timed.settle(r, cheat));
        assertTrue(r.on);
        assertEquals(30, r.limit);
        assertEquals(120, r.block);
        assertTrue(r.apps.containsKey("a"));
        assertEquals(DAY - HOUR, Timed.waitLeft(r.offAsked, cheat));
    }

    // ---- many random days, checked a second way ----

    /**
     * 400 random histories of saving the screen and of time passing. After every step the rules are compared with
     * what a plain record of the wishes says they must be: a stricter wish is in force at once; an easier one exactly
     * a day after it was first made and kept, never before; an app or the switch only goes without that day when it
     * was added or turned on less than ten minutes before.
     */
    @Test
    public void randomHistoriesAgreeWithARecordOfTheWishes() {
        String[] names = {"a", "b", "c", "d"};
        int steps = 0;
        for (int run = 0; run < 400; run++) {
            Random rnd = new Random(run);
            Timed.Rules r = new Timed.Rules();
            long t = 0;
            // The record: what is in force, and for each easier wish when it was first made.
            boolean on = false;
            long onAt = 0;
            Long offWish = null;
            int limit = 30;
            int block = 120;
            int[] limitWish = null;      // {value}
            long limitWishAt = 0;
            int[] blockWish = null;
            long blockWishAt = 0;
            Map<String, Long> added = new HashMap<>();
            Map<String, Long> leaveWish = new HashMap<>();
            for (int step = 0; step < 60; step++, steps++) {
                String where = "run " + run + " step " + step;
                t += new long[]{MIN, 4 * MIN, 9 * MIN, HOUR, 5 * HOUR, 11 * HOUR, 13 * HOUR, DAY - MIN, DAY}[rnd.nextInt(9)];
                // What the record says after that much time.
                if (on && offWish != null && t - offWish >= DAY) {
                    on = false;
                }
                if (!on) {
                    offWish = null;
                    if (limitWish != null) {
                        limit = limitWish[0];
                        limitWish = null;
                    }
                    if (blockWish != null) {
                        block = blockWish[0];
                        blockWish = null;
                    }
                    for (String p : leaveWish.keySet()) {
                        added.remove(p);
                    }
                    leaveWish.clear();
                } else {
                    if (limitWish != null && t - limitWishAt >= DAY) {
                        limit = limitWish[0];
                        limitWish = null;
                    }
                    if (blockWish != null && t - blockWishAt >= DAY) {
                        block = blockWish[0];
                        blockWish = null;
                    }
                    for (String p : new ArrayList<>(leaveWish.keySet())) {
                        if (t - leaveWish.get(p) >= DAY) {
                            leaveWish.remove(p);
                            added.remove(p);
                        }
                    }
                }
                if (rnd.nextInt(3) == 0) {
                    Timed.settle(r, at(t));
                } else {
                    boolean wOn = rnd.nextInt(4) != 0;
                    int wLimit = new int[]{5, 10, 20, 30, 45, 60, 90}[rnd.nextInt(7)];
                    int wBlock = new int[]{30, 60, 90, 120, 180, 240}[rnd.nextInt(6)];
                    Set<String> wApps = new TreeSet<>();
                    for (String n : names) {
                        if (rnd.nextBoolean()) {
                            wApps.add(n);
                        }
                    }
                    Timed.change(r, wOn, wLimit, wBlock, wApps, at(t));
                    // The record of this save.
                    if (on && !wOn && t - onAt < 10 * MIN) {
                        on = false;
                        offWish = null;
                        if (limitWish != null) {
                            limit = limitWish[0];
                        }
                        if (blockWish != null) {
                            block = blockWish[0];
                        }
                        for (String p : leaveWish.keySet()) {
                            added.remove(p);
                        }
                        leaveWish.clear();
                        limitWish = null;
                        blockWish = null;
                    }
                    if (!on) {
                        limit = wLimit;
                        block = wBlock;
                        limitWish = null;
                        blockWish = null;
                        added.clear();
                        for (String p : wApps) {
                            added.put(p, t);
                        }
                        on = wOn;
                        onAt = t;
                    } else {
                        if (wOn) {
                            offWish = null;
                        } else if (offWish == null) {
                            offWish = t;
                        }
                        if (wLimit <= limit) {
                            limit = wLimit;
                            limitWish = null;
                        } else {
                            if (limitWish == null || wLimit > limitWish[0]) {
                                limitWishAt = t;
                            }
                            limitWish = new int[]{wLimit};
                        }
                        if (wBlock >= block) {
                            block = wBlock;
                            blockWish = null;
                        } else {
                            if (blockWish == null || wBlock < blockWish[0]) {
                                blockWishAt = t;
                            }
                            blockWish = new int[]{wBlock};
                        }
                        for (String p : wApps) {
                            if (!added.containsKey(p)) {
                                added.put(p, t);
                            }
                            leaveWish.remove(p);
                        }
                        for (String p : new ArrayList<>(added.keySet())) {
                            if (wApps.contains(p)) {
                                continue;
                            }
                            if (t - added.get(p) < 10 * MIN) {
                                added.remove(p);
                                leaveWish.remove(p);
                            } else if (!leaveWish.containsKey(p)) {
                                leaveWish.put(p, t);
                            }
                        }
                    }
                }
                assertEquals(where + ": on", on, r.on);
                assertEquals(where + ": the limit in force", limit, r.limit);
                assertEquals(where + ": the block in force", block, r.block);
                assertEquals(where + ": the apps on the list", new TreeSet<>(added.keySet()), r.apps.keySet());
                assertEquals(where + ": the limit that waits", on && limitWish != null ? limitWish[0] : 0, r.limitNext);
                assertEquals(where + ": the block that waits", on && blockWish != null ? blockWish[0] : 0, r.blockNext);
                assertEquals(where + ": switching off waits", on && offWish != null, r.offAsked != null);
                Set<String> leaving = new TreeSet<>(r.apps.keySet());
                leaving.removeAll(r.wantedApps());
                assertEquals(where + ": the apps that are leaving", new TreeSet<>(leaveWish.keySet()), leaving);
            }
        }
        assertEquals(24_000, steps);
    }

    @Test
    public void whatTheFormShowsIsWhatWasAskedLast() {
        Timed.Rules r = on("a", "b");
        Timed.change(r, false, 60, 30, set("a"), at(HOUR));
        assertFalse(r.wantedOn());
        assertEquals(60, r.wantedLimit());
        assertEquals(30, r.wantedBlock());
        assertEquals(set("a"), r.wantedApps());
        List<String> all = new ArrayList<>(r.apps.keySet());
        assertEquals(Arrays.asList("a", "b"), all);
    }
}
