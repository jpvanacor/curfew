package io.github.jpvanacor.curfew;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Following Orders of the Day. Its app hands over the real hours of each day (study, work, the night), and the three
 * ready-made schedules use them instead of their fixed weekly times: the wake ladder, the tuning, the work timer and
 * one-off events all move those hours from day to day.
 *
 * Orders' data is one line per stretch of time: "S|start|end" (study), "W|start|end" (work),
 * "N|start|end" (wind-down to the alarm), with the times in epoch milliseconds.
 * "s|start|end" is a soft stretch of study: one that is the user's pick in Orders and can still be called off there
 * (the office morning, which is study unless the gym is picked). Curfew blocks during it, but strict mode never holds
 * it: it is not promised and not locked, so picking the gym in Orders frees the phone at once.
 *
 * No Android classes here, so the unit tests run on the JVM.
 */
final class OrdersLink {
    /** Orders plans a week ahead each time it writes; a day less than that, the data is still trusted. */
    static final long FRESH_MS = 6L * 24 * 60 * 60 * 1000;
    /** No stretch is longer than this (a sick day's night is 11 hours). A longer one is cut, not believed. */
    static final long MAX_SPAN_MS = 14L * 60 * 60 * 1000;
    private static final int MAX_SPANS = 400;

    private OrdersLink() {
    }

    /** One stretch of time on the wall clock, in epoch milliseconds. */
    static final class Span {
        final long start;
        final long end;

        Span(long start, long end) {
            this.start = start;
            this.end = end;
        }
    }

    /** The ready-made schedule a line belongs to, or null. */
    static String presetOf(String kind) {
        switch (kind) {
            case "S":
                return Presets.STUDY;
            case "W":
                return Presets.WORK;
            case "N":
                return Presets.SCREENS_OFF;
            default:
                return null;
        }
    }

    /** The ready-made schedule a soft line belongs to, or null. */
    static String softPresetOf(String kind) {
        return "s".equals(kind) ? Presets.STUDY : null;
    }

    /**
     * Orders' firm stretches per ready-made schedule, joined and in order: the ones strict mode holds.
     * Lines that make no sense are skipped.
     */
    static Map<String, List<Span>> parse(String data) {
        return lines(data, false);
    }

    /** Orders' soft stretches per ready-made schedule: blocked during, never held. */
    static Map<String, List<Span>> parseSoft(String data) {
        return lines(data, true);
    }

    private static Map<String, List<Span>> lines(String data, boolean soft) {
        Map<String, List<Span>> raw = new HashMap<>();
        for (String id : Presets.ids()) {
            raw.put(id, new ArrayList<>());
        }
        if (data != null && !data.isEmpty()) {
            int taken = 0;
            for (String line : data.split("\n")) {
                String[] p = line.trim().split("\\|");
                if (p.length < 3 || taken >= MAX_SPANS) {
                    continue;
                }
                String id = soft ? softPresetOf(p[0]) : presetOf(p[0]);
                if (id == null) {
                    continue;
                }
                try {
                    long start = Long.parseLong(p[1].trim());
                    long end = Long.parseLong(p[2].trim());
                    if (start > 0 && end > start) {
                        raw.get(id).add(new Span(start, Math.min(end, start + MAX_SPAN_MS)));
                        taken++;
                    }
                } catch (NumberFormatException ignored) {
                    // A damaged line.
                }
            }
        }
        Map<String, List<Span>> out = new HashMap<>();
        for (Map.Entry<String, List<Span>> e : raw.entrySet()) {
            List<Span> joined = new ArrayList<>();
            for (Span s : merge(e.getValue())) {
                // Stretches that touch were joined: the limit holds for what they add up to as well.
                joined.add(new Span(s.start, Math.min(s.end, s.start + MAX_SPAN_MS)));
            }
            out.put(e.getKey(), joined);
        }
        return out;
    }

    /** True while data written at that moment can still be used. */
    static boolean fresh(long writtenAt, long now) {
        return writtenAt > 0 && now - writtenAt < FRESH_MS && writtenAt - now < 60L * 60 * 1000;
    }

    /** The same stretches with the ones that overlap or touch joined, in order. */
    static List<Span> merge(List<Span> spans) {
        List<Span> sorted = new ArrayList<>(spans);
        Collections.sort(sorted, (a, b) -> Long.compare(a.start, b.start));
        List<Span> out = new ArrayList<>();
        for (Span s : sorted) {
            if (s.end <= s.start) {
                continue;
            }
            if (!out.isEmpty() && s.start <= out.get(out.size() - 1).end) {
                Span last = out.remove(out.size() - 1);
                out.add(new Span(last.start, Math.max(last.end, s.end)));
            } else {
                out.add(s);
            }
        }
        return out;
    }

    /** When the stretch running at this moment ends, or -1 if none is running. */
    static long runningEnd(List<Span> spans, long now) {
        long end = -1;
        if (spans != null) {
            for (Span s : spans) {
                if (s.start <= now && now < s.end) {
                    end = Math.max(end, s.end);
                }
            }
        }
        return end;
    }

    /**
     * When the block running at this moment ends, or -1 if none is running. The source decides (Orders' hours, or the
     * fixed weekly times). In strict mode what was promised for today counts as well, so a block can't end sooner
     * than it was going to.
     */
    static long endOf(List<Span> source, List<Span> promised, long now, boolean strict) {
        long end = runningEnd(source, now);
        return strict ? Math.max(end, runningEnd(promised, now)) : end;
    }

    /** Today's part: the stretches that start before the coming midnight and have not ended yet. */
    static List<Span> today(List<Span> spans, long now, long midnight) {
        List<Span> out = new ArrayList<>();
        if (spans != null) {
            for (Span s : spans) {
                if (s.start < midnight && s.end > now) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    /**
     * What is promised for today, from what was promised before and what the source says now.
     * Strict mode: the promise only grows. A block promised earlier today stays, even if Orders no longer has it
     * (a day marked off, a one-off event, the work timer ending early); new or longer blocks are added.
     * Shorter hours reach the promise the next day, when it is made again from the source.
     * Without strict mode the promise is simply what the source says now.
     */
    static List<Span> accept(List<Span> promised, List<Span> source, long now, long midnight, boolean strict) {
        List<Span> all = new ArrayList<>(today(source, now, midnight));
        if (strict) {
            all.addAll(today(promised, now, midnight));
        }
        return merge(all);
    }

    /** The fixed weekly times as stretches on the wall clock: the ones that start yesterday, today or tomorrow. */
    static List<Span> weekly(List<Window> windows, ZonedDateTime now) {
        List<Span> out = new ArrayList<>();
        ZonedDateTime day0 = now.truncatedTo(ChronoUnit.DAYS);
        for (int off = -1; off <= 1; off++) {
            ZonedDateTime day = day0.plusDays(off);
            int dayIndex = day.getDayOfWeek().getValue() - 1;
            for (Window w : windows) {
                if ((w.days & (1 << dayIndex)) == 0) {
                    continue;
                }
                ZonedDateTime start = day.plusMinutes(w.start);
                ZonedDateTime end = start.plusMinutes(ScheduleMath.durationMinutes(w.start, w.end));
                out.add(new Span(start.toInstant().toEpochMilli(), end.toInstant().toEpochMilli()));
            }
        }
        return merge(out);
    }

    /** The coming midnight, in epoch milliseconds. */
    static long midnight(ZonedDateTime now) {
        return now.truncatedTo(ChronoUnit.DAYS).plusDays(1).toInstant().toEpochMilli();
    }

    /** Stretches as text, to keep them: "start-end,start-end". */
    static String write(List<Span> spans) {
        StringBuilder sb = new StringBuilder();
        if (spans != null) {
            for (Span s : spans) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(s.start).append('-').append(s.end);
            }
        }
        return sb.toString();
    }

    static List<Span> read(String text) {
        List<Span> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String part : text.split(",")) {
            int dash = part.indexOf('-');
            if (dash <= 0) {
                continue;
            }
            try {
                long start = Long.parseLong(part.substring(0, dash));
                long end = Long.parseLong(part.substring(dash + 1));
                if (end > start) {
                    out.add(new Span(start, end));
                }
            } catch (NumberFormatException ignored) {
                // A damaged entry.
            }
        }
        return merge(out);
    }
}
