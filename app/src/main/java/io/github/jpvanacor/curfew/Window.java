package io.github.jpvanacor.curfew;

/**
 * One weekly time of a schedule: the days it starts, and from when to when.
 * No Android classes here, so the unit tests run on the JVM.
 */
public final class Window {
    /** Bit 0 is Monday ... bit 6 is Sunday. */
    public int days;
    /** Minutes after midnight. */
    public int start;
    /** Minutes after midnight. Before start: ends the next day. Equal to start: lasts 24 hours. */
    public int end;

    public Window(int days, int start, int end) {
        this.days = days;
        this.start = start;
        this.end = end;
    }

    public Window copy() {
        return new Window(days, start, end);
    }

    /** Minutes left if this time is running now, otherwise -1. */
    public int remainingMinutes(int dayIndex, int minute) {
        return ScheduleMath.remainingMinutes(days, start, end, dayIndex, minute);
    }

    public String timeLabel() {
        String label = ScheduleMath.hhmm(start) + " - " + ScheduleMath.hhmm(end);
        if (end == start) {
            return label + " (24 h)";
        }
        return end < start ? label + " (next day)" : label;
    }

    public String label() {
        return ScheduleMath.daysLabel(days) + "  " + timeLabel();
    }
}
