package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ScheduleMathTest {
    private static final int MON = 0;
    private static final int TUE = 1;
    private static final int WED = 2;
    private static final int THU = 3;
    private static final int FRI = 4;
    private static final int SAT = 5;
    private static final int SUN = 6;

    private static int at(int hour, int minute) {
        return hour * 60 + minute;
    }

    @Test
    public void windowInsideOneDay() {
        int days = 1 << MON;
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(8, 0), at(12, 0), MON, at(7, 59)));
        assertEquals(240, ScheduleMath.remainingMinutes(days, at(8, 0), at(12, 0), MON, at(8, 0)));
        assertEquals(1, ScheduleMath.remainingMinutes(days, at(8, 0), at(12, 0), MON, at(11, 59)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(8, 0), at(12, 0), MON, at(12, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(8, 0), at(12, 0), TUE, at(9, 0)));
    }

    @Test
    public void nightWindowBelongsToTheDayItStarts() {
        int days = 1 << MON; // Monday 22:00 to Tuesday 07:00
        assertEquals(540, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), MON, at(22, 0)));
        assertEquals(420, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), TUE, at(0, 0)));
        assertEquals(1, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), TUE, at(6, 59)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), TUE, at(7, 0)));
        // Monday early morning belongs to Sunday night, which is not on.
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), MON, at(6, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), TUE, at(22, 0)));
    }

    @Test
    public void sundayNightRunsIntoMonday() {
        int days = 1 << SUN;
        assertEquals(60, ScheduleMath.remainingMinutes(days, at(23, 0), at(1, 0), MON, at(0, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(23, 0), at(1, 0), MON, at(23, 0)));
    }

    @Test
    public void equalStartAndEndLasts24Hours() {
        int days = 1 << MON;
        assertEquals(1440, ScheduleMath.remainingMinutes(days, at(9, 0), at(9, 0), MON, at(9, 0)));
        assertEquals(60, ScheduleMath.remainingMinutes(days, at(9, 0), at(9, 0), TUE, at(8, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(9, 0), at(9, 0), TUE, at(9, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(9, 0), at(9, 0), MON, at(8, 59)));
    }

    @Test
    public void backToBackDaysStayBlocked() {
        int days = ScheduleMath.ALL_DAYS; // 22:00 to 07:00 every night
        assertEquals(60, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), WED, at(6, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), WED, at(12, 0)));
        assertEquals(480, ScheduleMath.remainingMinutes(days, at(22, 0), at(7, 0), WED, at(23, 0)));
    }

    @Test
    public void severalTimesUseTheRunningOneThatEndsLast() {
        List<Window> times = Arrays.asList(
                new Window((1 << MON) | (1 << TUE), at(8, 45), at(10, 0)),
                new Window(1 << MON, at(20, 20), at(20, 50)),
                new Window((1 << SUN) | (1 << MON), at(22, 15), at(6, 45)),
                new Window(1 << THU, at(8, 0), at(10, 0)),
                new Window(1 << THU, at(9, 0), at(12, 0)));
        assertEquals(75, ScheduleMath.remainingMinutes(times, MON, at(8, 45)));
        assertEquals(-1, ScheduleMath.remainingMinutes(times, MON, at(12, 0)));
        assertEquals(30, ScheduleMath.remainingMinutes(times, MON, at(20, 20)));
        assertEquals(510, ScheduleMath.remainingMinutes(times, MON, at(22, 15)));
        assertEquals(405, ScheduleMath.remainingMinutes(times, MON, at(0, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(times, WED, at(0, 0)));
        assertEquals(150, ScheduleMath.remainingMinutes(times, THU, at(9, 30)));
        assertEquals(-1, ScheduleMath.remainingMinutes(new ArrayList<>(), MON, at(9, 0)));
    }

    @Test
    public void readyMadeBlocksFollowTheOrdersRoutine() {
        List<Window> study = Presets.windows(Presets.STUDY);
        assertEquals(75, ScheduleMath.remainingMinutes(study, MON, at(8, 45)));
        // Wednesday at the office: the morning is study or the gym, as picked that day, so no fixed time stands for it.
        assertEquals(-1, ScheduleMath.remainingMinutes(study, WED, at(7, 25)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, WED, at(8, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, WED, at(8, 45)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, MON, at(7, 25)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, WED, at(9, 30)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, WED, at(20, 30)));
        assertEquals(30, ScheduleMath.remainingMinutes(study, THU, at(20, 20)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, FRI, at(20, 30)));
        assertEquals(165, ScheduleMath.remainingMinutes(study, SUN, at(8, 10)));
        assertEquals(90, ScheduleMath.remainingMinutes(study, SAT, at(16, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(study, SUN, at(16, 0)));

        List<Window> night = Presets.windows(Presets.SCREENS_OFF);
        assertEquals(510, ScheduleMath.remainingMinutes(night, MON, at(22, 15)));
        assertEquals(45, ScheduleMath.remainingMinutes(night, TUE, at(6, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(night, FRI, at(22, 30)));
        assertEquals(495, ScheduleMath.remainingMinutes(night, FRI, at(23, 15)));
        assertEquals(30, ScheduleMath.remainingMinutes(night, SUN, at(7, 0)));
        assertEquals(1, ScheduleMath.remainingMinutes(night, MON, at(6, 44)));
        assertEquals(-1, ScheduleMath.remainingMinutes(night, SAT, at(12, 0)));

        List<Window> work = Presets.windows(Presets.WORK);
        assertEquals(110, ScheduleMath.remainingMinutes(work, WED, at(10, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(work, WED, at(12, 30)));
        assertEquals(360, ScheduleMath.remainingMinutes(work, FRI, at(13, 0)));
        assertEquals(-1, ScheduleMath.remainingMinutes(work, SAT, at(10, 0)));
    }

    @Test
    public void aReadyMadeScheduleLeftAsItCameGetsTheNewTimes() {
        // Study came with a Wednesday morning time twice: 08:45 - 09:00 first, then 07:25 - 08:30.
        List<List<Window>> earlier = Presets.windowsBefore(Presets.STUDY);
        assertEquals(2, earlier.size());
        assertEquals(15, ScheduleMath.remainingMinutes(earlier.get(0), WED, at(8, 45)));
        assertEquals(-1, ScheduleMath.remainingMinutes(earlier.get(0), WED, at(7, 25)));
        assertEquals(65, ScheduleMath.remainingMinutes(earlier.get(1), WED, at(7, 25)));
        assertEquals(-1, ScheduleMath.remainingMinutes(earlier.get(1), WED, at(8, 45)));
        for (List<Window> before : earlier) {
            // Left as it came: it gets today's times, with no Wednesday morning, and the rest as it was.
            List<Window> now = Presets.refreshed(Presets.STUDY, before);
            assertEquals(4, now.size());
            for (int m = 0; m < 24 * 60; m += 5) {
                assertEquals(-1, ScheduleMath.remainingMinutes(now, WED, m));
            }
            assertEquals(75, ScheduleMath.remainingMinutes(now, MON, at(8, 45)));
            assertEquals(30, ScheduleMath.remainingMinutes(now, THU, at(20, 20)));
            assertEquals(165, ScheduleMath.remainingMinutes(now, SUN, at(8, 10)));
            // The same times in another order are still the times it came with.
            List<Window> shuffled = new ArrayList<>(before);
            shuffled.add(shuffled.remove(0));
            assertEquals(4, Presets.refreshed(Presets.STUDY, shuffled).size());
            // Today's times: nothing to do, now and every time after.
            assertEquals(null, Presets.refreshed(Presets.STUDY, now));

            // Changed by hand, in any way: left alone.
            List<Window> edited = new ArrayList<>();
            for (Window w : before) {
                edited.add(w.copy());
            }
            edited.get(0).end = at(10, 30);
            assertEquals(null, Presets.refreshed(Presets.STUDY, edited));
            List<Window> fewer = new ArrayList<>(before);
            fewer.remove(4);
            assertEquals(null, Presets.refreshed(Presets.STUDY, fewer));
            List<Window> more = new ArrayList<>(before);
            more.add(new Window(1 << SUN, at(16, 0), at(17, 0)));
            assertEquals(null, Presets.refreshed(Presets.STUDY, more));
            List<Window> twice = new ArrayList<>(before);
            twice.set(4, twice.get(3).copy());
            assertEquals(null, Presets.refreshed(Presets.STUDY, twice));
        }
        assertEquals(null, Presets.refreshed(Presets.STUDY, Presets.windows(Presets.STUDY)));
        assertEquals(null, Presets.refreshed(Presets.STUDY, new ArrayList<>()));
        assertEquals(null, Presets.refreshed(Presets.STUDY, null));

        // The other two never changed, and a schedule of the user's own is never touched.
        assertTrue(Presets.windowsBefore(Presets.WORK).isEmpty());
        assertTrue(Presets.windowsBefore(Presets.SCREENS_OFF).isEmpty());
        assertEquals(null, Presets.refreshed(Presets.WORK, Presets.windows(Presets.WORK)));
        assertEquals(null, Presets.refreshed(Presets.SCREENS_OFF, Presets.windows(Presets.SCREENS_OFF)));
        assertEquals(null, Presets.refreshed("own-1", earlier.get(0)));
        assertEquals(null, Presets.refreshed("own-1", earlier.get(1)));
    }

    @Test
    public void blockAndAllowModes() {
        assertTrue(ScheduleMath.blocks(false, true));
        assertFalse(ScheduleMath.blocks(false, false));
        assertFalse(ScheduleMath.blocks(true, true));
        assertTrue(ScheduleMath.blocks(true, false));
    }

    @Test
    public void labels() {
        assertEquals("Every day", ScheduleMath.daysLabel(ScheduleMath.ALL_DAYS));
        assertEquals("Weekdays", ScheduleMath.daysLabel(ScheduleMath.WEEKDAYS));
        assertEquals("Weekend", ScheduleMath.daysLabel(ScheduleMath.WEEKEND));
        assertEquals("Mon, Wed", ScheduleMath.daysLabel((1 << MON) | (1 << WED)));
        assertEquals("07:05", ScheduleMath.hhmm(at(7, 5)));
        assertEquals("9 h", ScheduleMath.duration(ScheduleMath.durationMinutes(at(22, 0), at(7, 0))));
        assertEquals("1 h 30 min", ScheduleMath.duration(90));
        assertEquals("45 min", ScheduleMath.duration(45));
    }

    @Test
    public void whatIsLeftOfAnAllowanceIsRoundedUpToTheMinute() {
        assertEquals("20 min", ScheduleMath.left(20 * 60_000L));
        assertEquals("20 min", ScheduleMath.left(19 * 60_000L + 1));
        assertEquals("19 min", ScheduleMath.left(19 * 60_000L));
        assertEquals("1 min", ScheduleMath.left(60_000L));
        assertEquals("less than 1 min", ScheduleMath.left(59_999L));
        assertEquals("less than 1 min", ScheduleMath.left(0));
        assertEquals("1 h 30 min", ScheduleMath.left(90 * 60_000L));
        assertEquals("2 h", ScheduleMath.left(119 * 60_000L + 500));
    }

    @Test
    public void timesThatLeaveNoGapCoverTheWeek() {
        List<Window> w = new ArrayList<>();
        assertFalse(ScheduleMath.coversWeek(w));
        // 24 hours every day.
        w.add(new Window(ScheduleMath.ALL_DAYS, at(6, 0), at(6, 0)));
        assertTrue(ScheduleMath.coversWeek(w));
        // One day short.
        w.set(0, new Window(ScheduleMath.ALL_DAYS & ~(1 << WED), at(6, 0), at(6, 0)));
        assertFalse(ScheduleMath.coversWeek(w));
        // One minute short every day.
        w.set(0, new Window(ScheduleMath.ALL_DAYS, at(0, 0), at(23, 59)));
        assertFalse(ScheduleMath.coversWeek(w));
        // Day and night, back to back.
        w.clear();
        w.add(new Window(ScheduleMath.ALL_DAYS, at(7, 0), at(22, 0)));
        w.add(new Window(ScheduleMath.ALL_DAYS, at(22, 0), at(7, 0)));
        assertTrue(ScheduleMath.coversWeek(w));
        w.set(1, new Window(ScheduleMath.ALL_DAYS, at(22, 1), at(7, 0)));
        assertFalse(ScheduleMath.coversWeek(w));
        // Sunday night wraps into Monday morning.
        w.clear();
        w.add(new Window(ScheduleMath.ALL_DAYS, at(9, 0), at(21, 0)));
        w.add(new Window(ScheduleMath.ALL_DAYS & ~(1 << SUN), at(21, 0), at(9, 0)));
        assertFalse(ScheduleMath.coversWeek(w));
        w.add(new Window(1 << SUN, at(20, 0), at(9, 30)));
        assertTrue(ScheduleMath.coversWeek(w));
        // The ready-made schedules leave most of the week free.
        for (String id : Presets.ids()) {
            assertFalse(ScheduleMath.coversWeek(Presets.windows(id)));
        }
    }

    @Test
    public void onlyAScheduleOfYourOwnCanHaveAnAllowance() {
        Schedule own = Schedule.newDefault(1);
        assertFalse(own.limited());
        own.limitMinutes = 20;
        assertTrue(own.limited());
        assertEquals(20 * 60_000L, own.limitMs());
        assertEquals(20, own.copy().limitMinutes);
        assertTrue(own.copy().limited());
        for (String id : Presets.ids()) {
            Schedule ready = new Schedule();
            ready.id = id;
            ready.windows = Presets.windows(id);
            ready.limitMinutes = 20;
            assertFalse(ready.limited());
        }
    }

    @Test
    public void coveringTheWeekMeansNoMinuteIsFree() {
        java.util.Random r = new java.util.Random(5);
        int covered = 0;
        for (int round = 0; round < 3000; round++) {
            List<Window> w = new ArrayList<>();
            int n = 1 + r.nextInt(4);
            for (int i = 0; i < n; i++) {
                int start = r.nextInt(24) * 60;
                // Long times and many days, so that a good share of the rounds do cover the week.
                int length = r.nextInt(3) == 0 ? 1440 : 600 + r.nextInt(14) * 60;
                int days = r.nextInt(3) == 0 ? ScheduleMath.ALL_DAYS : ScheduleMath.ALL_DAYS & ~(1 << r.nextInt(7));
                w.add(new Window(days, start, (start + length) % 1440));
            }
            boolean free = false;
            for (int day = 0; day < 7 && !free; day++) {
                for (int minute = 0; minute < 1440 && !free; minute++) {
                    free = ScheduleMath.remainingMinutes(w, day, minute) < 0;
                }
            }
            assertEquals("round " + round, !free, ScheduleMath.coversWeek(w));
            if (!free) {
                covered++;
            }
        }
        assertTrue("both answers came up often: " + covered, covered > 300 && covered < 2700);
    }
}
