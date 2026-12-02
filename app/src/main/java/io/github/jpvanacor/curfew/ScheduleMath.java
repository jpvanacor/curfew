package io.github.jpvanacor.curfew;

import java.util.List;
import java.util.Locale;

/**
 * The time rules of a schedule. No Android classes here, so the unit tests run on the JVM.
 *
 * Days are a bit mask: bit 0 is Monday ... bit 6 is Sunday.
 * Times are minutes after midnight (0 to 1439).
 * A window whose end is before its start ends the next day; the days say when it starts.
 * A window whose end equals its start lasts 24 hours.
 */
public final class ScheduleMath {
    public static final int MINUTES_PER_DAY = 24 * 60;
    public static final int ALL_DAYS = 0b1111111;
    public static final int WEEKDAYS = 0b0011111;
    public static final int WEEKEND = 0b1100000;

    private static final String[] SHORT_DAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    private ScheduleMath() {
    }

    /**
     * Minutes left in the window at this moment, or -1 if the window is not running.
     *
     * @param dayIndex 0 = Monday ... 6 = Sunday
     * @param minute   minutes after midnight, 0 to 1439
     */
    public static int remainingMinutes(int days, int start, int end, int dayIndex, int minute) {
        boolean today = (days & (1 << dayIndex)) != 0;
        boolean yesterday = (days & (1 << ((dayIndex + 6) % 7))) != 0;
        if (start < end) {
            return (today && minute >= start && minute < end) ? end - minute : -1;
        }
        // Runs past midnight (end before start) or lasts 24 hours (end equals start).
        if (today && minute >= start) {
            return MINUTES_PER_DAY - minute + end;
        }
        if (yesterday && minute < end) {
            return end - minute;
        }
        return -1;
    }

    /**
     * The day the window running at this moment started: 0 for today, 1 for yesterday, or -1 if the window is not
     * running. It runs exactly when remainingMinutes says so.
     */
    public static int startedDaysAgo(int days, int start, int end, int dayIndex, int minute) {
        boolean today = (days & (1 << dayIndex)) != 0;
        boolean yesterday = (days & (1 << ((dayIndex + 6) % 7))) != 0;
        if (start < end) {
            return (today && minute >= start && minute < end) ? 0 : -1;
        }
        if (today && minute >= start) {
            return 0;
        }
        if (yesterday && minute < end) {
            return 1;
        }
        return -1;
    }

    /** Minutes left in the running time that ends last, or -1 if none of the times is running. */
    public static int remainingMinutes(List<Window> windows, int dayIndex, int minute) {
        int best = -1;
        for (Window w : windows) {
            best = Math.max(best, w.remainingMinutes(dayIndex, minute));
        }
        return best;
    }

    public static int durationMinutes(int start, int end) {
        return start < end ? end - start : MINUTES_PER_DAY - start + end;
    }

    public static String hhmm(int minutes) {
        int m = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY;
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }

    public static String duration(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (h == 0) {
            return m + " min";
        }
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }

    /** What is left of an allowance, in words: "8 min", rounded up to the minute, or "less than 1 min". */
    public static String left(long leftMs) {
        if (leftMs < 60_000) {
            return "less than 1 min";
        }
        return duration((int) ((leftMs + 59_999) / 60_000));
    }

    /** True if the times leave no minute of the week free: such a schedule is always running. */
    public static boolean coversWeek(List<Window> windows) {
        boolean[] covered = new boolean[7 * MINUTES_PER_DAY];
        for (Window w : windows) {
            int length = durationMinutes(w.start, w.end);
            for (int d = 0; d < 7; d++) {
                if ((w.days & (1 << d)) == 0) {
                    continue;
                }
                int from = d * MINUTES_PER_DAY + w.start;
                for (int i = 0; i < length; i++) {
                    covered[(from + i) % covered.length] = true;
                }
            }
        }
        for (boolean c : covered) {
            if (!c) {
                return false;
            }
        }
        return true;
    }

    public static String dayShort(int dayIndex) {
        return SHORT_DAYS[dayIndex];
    }

    public static String daysLabel(int days) {
        days &= ALL_DAYS;
        if (days == ALL_DAYS) {
            return "Every day";
        }
        if (days == WEEKDAYS) {
            return "Weekdays";
        }
        if (days == WEEKEND) {
            return "Weekend";
        }
        if (days == 0) {
            return "No days";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((days & (1 << i)) != 0) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(SHORT_DAYS[i]);
            }
        }
        return sb.toString();
    }

    /** True if a schedule in this mode blocks an app that is (or is not) on its list. */
    public static boolean blocks(boolean allowMode, boolean listed) {
        return allowMode != listed;
    }
}
