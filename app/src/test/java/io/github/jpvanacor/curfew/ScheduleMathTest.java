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
        assertEquals(15, ScheduleMath.remainingMinutes(study, WED, at(8, 45)));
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
}
