package io.github.jpvanacor.curfew;

import android.content.Context;
import android.content.FakePrefs;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Allowances, end to end, in plain Java: the real Engine, Store, Allowance and Ticker run against the fake phone
 * (tests/follow/fake). The simulation plays the watcher: it looks every 600 ms while an app is in front, the way
 * WatchService.check() does. See run.sh.
 */
public final class LimitSim {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    /** Tuesday 1 December 2026, 00:00. */
    private static final ZonedDateTime TUE = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZONE);
    private static final long MIN = 60_000L;
    private static final long LOOK_MS = 600;
    private static final String EVENING = "own-evening";
    private static final String INSTAGRAM = "com.instagram.android";
    private static final String YOUTUBE = "com.google.android.youtube";
    private static final String WHATSAPP = "com.whatsapp";
    private static final String LAUNCHER = "com.sec.android.app.launcher";
    private static final String SETTINGS = "com.android.settings";

    private static final SimClock CLOCK = new SimClock();
    private static Context ctx;
    private static Ticker ticker = new Ticker();
    private static int checks;
    private static int fails;

    private static final class SimClock extends Clock {
        long ms;

        @Override
        public ZoneId getZone() {
            return ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(ms);
        }

        @Override
        public long millis() {
            return ms;
        }
    }

    private LimitSim() {
    }

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) {
            fails++;
            System.out.println("  FAIL " + what);
        }
    }

    private static void same(String expected, String got, String what) {
        ok(expected.equals(got), what + ": expected [" + expected + "], got [" + got + "]");
    }

    private static long at(int day, int hour, int minute) {
        return TUE.plusDays(day).plusHours(hour).plusMinutes(minute).toInstant().toEpochMilli();
    }

    /** Time passes: the wall clock and the clock since boot move together. */
    private static void pass(long ms) {
        if (ms < 0) {
            throw new IllegalStateException("time only passes forward");
        }
        CLOCK.ms += ms;
        SystemClock.elapsed += ms;
    }

    private static void time(int day, int hour, int minute) {
        pass(at(day, hour, minute) - CLOCK.ms);
    }

    private static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** The apps the phone never blocks: here the launcher and Curfew itself. The real list comes from the phone. */
    private static void essentials() throws Exception {
        field(Engine.class, "essentials").set(null, new HashSet<>(Arrays.asList(LAUNCHER, "io.github.jpvanacor.curfew")));
        field(Engine.class, "essentialsAt").setLong(null, SystemClock.elapsed);
    }

    /** Curfew's process dies and starts again: what is in memory is gone, what was saved is read back. */
    private static void restart() throws Exception {
        field(Store.class, "instance").set(null, null);
        field(OrdersSync.class, "asked").setBoolean(null, true);
        field(OrdersSync.class, "pulling").setBoolean(null, false);
        field(OrdersSync.class, "pulledElapsed").setLong(null, -1);
        field(OrdersSync.class, "settled").setBoolean(null, false);
        Handler.POSTED.clear();
        ticker = new Ticker();
    }

    /** The phone restarts: the clock since boot starts again and the boot count goes up. */
    private static void reboot() throws Exception {
        restart();
        SystemClock.elapsed = 45_000;
        Settings.Global.bootCount++;
    }

    private static Schedule evening(int limit) {
        Schedule s = new Schedule();
        s.id = EVENING;
        s.name = "Evening";
        s.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60, 22 * 60 + 15));
        s.apps.add(INSTAGRAM);
        s.apps.add(YOUTUBE);
        s.limitMinutes = limit;
        return s;
    }

    /** A new phone at this moment with these schedules. */
    private static Store freshPhone(long wall, Schedule... schedules) throws Exception {
        ctx = new Context();
        restart();
        CLOCK.ms = wall;
        SystemClock.elapsed = 3_600_000L;
        Store st = Store.get(ctx);
        st.schedules.addAll(Arrays.asList(schedules));
        st.saveSchedules();
        return st;
    }

    private static Engine.Look look() throws Exception {
        essentials();
        return Engine.look(ctx);
    }

    /**
     * One look of the watcher with this app in front, the screen on and the phone unlocked: the same steps as
     * WatchService.check(). True when an allowance ran out by it.
     */
    private static boolean watch(String pkg) throws Exception {
        Engine.Look look = look();
        Engine.Active reason = Engine.blocking(ctx, look.active, pkg);
        boolean timed = reason == null && Engine.timed(ctx, look.metered, pkg);
        long spent = ticker.step(SystemClock.elapsed, timed);
        return spent > 0 && Engine.count(ctx, look.metered, pkg, spent);
    }

    /** The app stays in front for this long. Returns how long it was until an allowance ran out, or -1. */
    private static long use(String pkg, long ms) throws Exception {
        long ranOutAfter = -1;
        watch(pkg);
        for (long t = 0; t < ms; t += LOOK_MS) {
            pass(LOOK_MS);
            if (watch(pkg) && ranOutAfter < 0) {
                ranOutAfter = t + LOOK_MS;
            }
        }
        // The app is left: the home screen is in front.
        watch(LAUNCHER);
        return ranOutAfter;
    }

    /** The screen goes off, as the watcher sees it. */
    private static void screenOff() {
        ticker.pause();
    }

    private static void save() {
        Store.get(ctx).saveUsage(Engine.now().toLocalDate().toEpochDay());
    }

    private static String when(long wall) {
        ZonedDateTime t = Instant.ofEpochMilli(wall).atZone(ZONE);
        ZonedDateTime now = Instant.ofEpochMilli(CLOCK.ms).atZone(ZONE);
        return t.format(DateTimeFormatter.ofPattern(t.toLocalDate().equals(now.toLocalDate()) ? "HH:mm" : "EEE HH:mm", Locale.ENGLISH));
    }

    /** "Evening blocks until 22:15" and "Evening 15 min left until 22:15", with "(held to ...)" in strict mode. */
    private static String show(Engine.Look look) {
        StringBuilder sb = new StringBuilder();
        for (Engine.Active a : look.active) {
            sb.append(sb.length() > 0 ? ", " : "").append(a.schedule.name).append(" blocks until ").append(when(a.endsAt));
            if (a.heldUntil > 0) {
                sb.append(" (held to ").append(when(a.heldUntil)).append(")");
            }
        }
        for (Engine.Metered m : look.metered) {
            sb.append(sb.length() > 0 ? ", " : "").append(m.schedule.name).append(" ").append(ScheduleMath.left(m.leftMs))
                    .append(" left until ").append(when(m.endsAt));
            if (m.heldUntil > 0) {
                sb.append(" (held to ").append(when(m.heldUntil)).append(")");
            }
        }
        return sb.toString();
    }

    private static void now(String expected, String what) throws Exception {
        same(expected, show(look()), what);
    }

    private static String blocker(String pkg) throws Exception {
        Engine.Look look = look();
        Engine.Active a = Engine.blocking(ctx, look.active, pkg);
        return a == null ? "free" : a.schedule.name;
    }

    private static long lockEnd(Schedule s) {
        ZonedDateTime now = Engine.now();
        return Engine.lockEndOf(Store.get(ctx), s, now, now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES), Engine.wallNow());
    }

    private static long usedMs(String id) {
        long total = 0;
        java.util.Map<Long, Long> used = Store.get(ctx).usage.get(id);
        if (used != null) {
            for (long v : used.values()) {
                total += v;
            }
        }
        return total;
    }

    private static String savedUsage() {
        return ((FakePrefs) ctx.getSharedPreferences("curfew", 0)).getString("usage", "");
    }

    private static void anEveningWithAnAllowance() throws Exception {
        System.out.println("An evening with 20 minutes for two apps");
        Store st = freshPhone(at(0, 18, 0), evening(20));
        now("", "18:00: before its time nothing runs");
        ok(use(INSTAGRAM, 10 * MIN) < 0 && usedMs(EVENING) == 0, "time on the app before 19:00 is not counted");
        time(0, 18, 59);
        pass(59_000);
        now("", "18:59:59: still nothing");
        pass(1_000);
        now("Evening 20 min left until 22:15", "19:00: the time opens with the full allowance");
        same("free", blocker(INSTAGRAM), "the app opens");

        ok(use(INSTAGRAM, 5 * MIN) < 0, "five minutes of Instagram do not use it up");
        ok(usedMs(EVENING) == 5 * MIN, "five minutes are counted: " + usedMs(EVENING) + " ms");
        now("Evening 15 min left until 22:15", "15 minutes are left");
        ok(use(WHATSAPP, 10 * MIN) < 0 && usedMs(EVENING) == 5 * MIN, "an app that is not on the list does not count");
        ok(use(LAUNCHER, 3 * MIN) < 0 && usedMs(EVENING) == 5 * MIN, "nor does the home screen");
        screenOff();
        pass(30 * MIN);
        ok(usedMs(EVENING) == 5 * MIN, "nor does half an hour with the screen off");
        now("Evening 15 min left until 22:15", "still 15 minutes at " + when(CLOCK.ms));

        long after = use(YOUTUBE, 20 * MIN);
        ok(after == 15 * MIN, "the other app shares the allowance: it runs out after 15 more minutes (" + after + " ms)");
        ok(usedMs(EVENING) == 20 * MIN, "no more than the allowance is counted");
        now("Evening blocks until 22:15", "from then it blocks until the time ends");
        same("Evening", blocker(INSTAGRAM), "Instagram is blocked");
        same("Evening", blocker(YOUTUBE), "YouTube is blocked");
        same("free", blocker(WHATSAPP), "WhatsApp is not");
        same("free", blocker(SETTINGS), "Settings is not");
        ok(Engine.latestHeld(look().active) == null && !Engine.isLocked(ctx, EVENING), "without strict mode nothing is held");

        time(0, 22, 14);
        now("Evening blocks until 22:15", "22:14: still blocked");
        time(0, 22, 15);
        now("", "22:15: the time is over, the apps are free");
        ok(use(INSTAGRAM, 30 * MIN) < 0 && usedMs(EVENING) == 20 * MIN, "outside the time nothing is counted");

        time(1, 19, 0);
        now("Evening 20 min left until 22:15", "Wednesday 19:00: a fresh allowance");
        ok(use(INSTAGRAM, 2 * MIN) < 0, "two minutes on Wednesday");
        now("Evening 18 min left until 22:15", "Wednesday has its own count");

        // Without strict mode the schedule can be changed at any time: a bigger allowance gives the difference.
        time(2, 19, 0);
        use(YOUTUBE, 20 * MIN);
        now("Evening blocks until 22:15", "Thursday: used up again");
        st.find(EVENING).limitMinutes = 30;
        st.saveSchedules();
        now("Evening 10 min left until 22:15", "raised to 30 minutes: 10 are left");
        st.find(EVENING).limitMinutes = 5;
        now("Evening blocks until 22:15", "lowered below what was used: blocked");
        st.find(EVENING).limitMinutes = 0;
        now("Evening blocks until 22:15", "no allowance at all: an ordinary block for the whole time");
        time(2, 22, 15);
        now("", "which ends with the time");
    }

    private static void whatWasUsedIsKept() throws Exception {
        System.out.println("Restarts keep what was used");
        freshPhone(at(0, 19, 10), evening(20));
        use(INSTAGRAM, 8 * MIN);
        now("Evening 12 min left until 22:15", "8 minutes used");
        ok(Store.get(ctx).usageDirty() && savedUsage().isEmpty(), "not written yet");
        save();
        ok(!Store.get(ctx).usageDirty() && savedUsage().contains("\"" + EVENING + "\""), "written: " + savedUsage());
        restart();
        now("Evening 12 min left until 22:15", "Curfew restarts: still 12 minutes");
        ok(Store.get(ctx).find(EVENING).limitMinutes == 20 && Store.get(ctx).find(EVENING).limited(), "the allowance itself was kept with the schedule");
        reboot();
        now("Evening 12 min left until 22:15", "the phone restarts: still 12 minutes");
        use(YOUTUBE, 12 * MIN);
        save();
        reboot();
        now("Evening blocks until 22:15", "used up, then a restart of the phone: still blocked");

        // What is not written yet is lost with the process: the watcher writes every 15 seconds and when it runs out.
        freshPhone(at(0, 19, 10), evening(20));
        use(INSTAGRAM, 8 * MIN);
        restart();
        now("Evening 20 min left until 22:15", "a restart before anything was written starts from what was saved");

        // Old entries go when the usage is written again; the schedules that are gone go too.
        Store st = freshPhone(at(0, 19, 10), evening(20));
        use(INSTAGRAM, 3 * MIN);
        save();
        String tuesday = "\"" + Allowance.key(TUE.toLocalDate().toEpochDay(), 19 * 60) + "\":" + 3 * MIN;
        ok(savedUsage().contains(tuesday), "Tuesday's 3 minutes are written under Tuesday 19:00: " + savedUsage());
        time(2, 19, 10);
        use(INSTAGRAM, 4 * MIN);
        save();
        ok(savedUsage().contains(tuesday), "two days later Tuesday's entry is still there");
        time(3, 19, 10);
        use(INSTAGRAM, 1 * MIN);
        save();
        ok(!savedUsage().contains(tuesday) && savedUsage().contains(":" + 4 * MIN) && savedUsage().contains(":" + 1 * MIN),
                "three days later it is dropped, the newer ones are kept: " + savedUsage());
        st.schedules.clear();
        st.saveSchedules();
        st.touchUsage();
        save();
        same("{}", savedUsage(), "a deleted schedule's usage is dropped");

        // A list kept by an earlier version has no allowance: it reads as none.
        ctx = new Context();
        restart();
        ((FakePrefs) ctx.getSharedPreferences("curfew", 0)).edit().putString("schedules",
                "[{\"id\":\"old\",\"name\":\"Old\",\"windows\":[{\"days\":127,\"start\":1140,\"end\":1335}],\"allowMode\":false,\"enabled\":true,\"apps\":[\"" + INSTAGRAM + "\"]}]").apply();
        CLOCK.ms = at(0, 19, 30);
        ok(Store.get(ctx).find("old").limitMinutes == 0 && !Store.get(ctx).find("old").limited(), "a schedule from before allowances has none");
        now("Old blocks until 22:15", "and blocks for its whole time, as before");
    }

    private static void strictMode() throws Exception {
        System.out.println("Strict mode and an allowance");
        Store st = freshPhone(at(0, 18, 30), evening(20));
        st.strict = true;
        st.saveStrict();
        now("", "18:30: nothing runs");
        ok(!Engine.isLocked(ctx, EVENING) && look().heldUntil() == 0, "before its time the schedule can be changed");
        time(0, 19, 0);
        now("Evening 20 min left until 22:15 (held to 22:15)", "19:00: the time opens and the schedule is held");
        Engine.Look open = look();
        ok(Engine.isLocked(ctx, EVENING) && open.heldUntil(EVENING) == at(0, 22, 15), "it can't be edited, turned off or deleted until 22:15");
        ok(open.heldUntil() == at(0, 22, 15), "strict mode can't be turned off until 22:15");
        ok(Engine.heldUntil(open.active) == 0 && Engine.latestHeld(open.active) == null, "Settings and the installer stay open: nothing is blocked yet");
        same("free", blocker(SETTINGS), "Settings opens");
        ok(st.locks.isEmpty(), "and no lock is kept on the clock since boot");
        // What the editor asks before saving: would strict mode hold this schedule right away, and until when?
        ok(lockEnd(st.find(EVENING)) == at(0, 22, 15), "saved now, it would be held until 22:15, minutes left or not");
        Schedule plain = st.find(EVENING).copy();
        plain.limitMinutes = 0;
        ok(lockEnd(plain) == at(0, 22, 15), "and so would the same schedule without an allowance");
        Schedule later = evening(20);
        later.windows.get(0).start = 20 * 60;
        ok(lockEnd(later) == -1, "one whose time has not started would not");

        long after = use(INSTAGRAM, 25 * MIN);
        ok(after == 20 * MIN, "used up after 20 minutes");
        Engine.Look out = look();
        same("Evening blocks until 22:15 (held to 22:15)", show(out), "now it blocks, and the block is held");
        ok(Engine.latestHeld(out.active) != null && Engine.latestHeld(out.active).schedule.id.equals(EVENING), "Settings and the installer are locked from now");
        ok(st.locks.containsKey(EVENING), "the lock is on the clock since boot");
        ok(Engine.isLocked(ctx, EVENING) && out.heldUntil() == at(0, 22, 15), "the schedule and strict mode stay held");

        // The phone's clock is put forward past the end: the block goes on for as long as it had left.
        long left = at(0, 22, 15) - CLOCK.ms;
        long real = CLOCK.ms;
        CLOCK.ms = at(0, 23, 30);
        Engine.Look moved = look();
        ok(moved.active.size() == 1 && moved.active.get(0).endsAt == CLOCK.ms + left && moved.active.get(0).heldUntil == CLOCK.ms + left,
                "clock put forward to 23:30: still blocked for the " + left / MIN + " minutes it had left");
        same("Evening", blocker(INSTAGRAM), "the app stays blocked");
        // And back by a day: the same.
        CLOCK.ms = real - 24 * 60 * MIN;
        Engine.Look back = look();
        ok(back.active.size() == 1 && back.active.get(0).endsAt == CLOCK.ms + left, "clock put back a day: still blocked for what it had left");
        CLOCK.ms = real;
        pass(left - 1000);
        now("Evening blocks until 22:15 (held to 22:15)", "a second before the end: blocked");
        pass(1000);
        now("", "22:15: over");
        ok(!Engine.isLocked(ctx, EVENING) && look().heldUntil() == 0 && st.locks.isEmpty(), "and nothing is held any more");

        // Used up, then the phone restarts: still blocked and held.
        time(1, 19, 0);
        use(YOUTUBE, 20 * MIN);
        save();
        reboot();
        now("Evening blocks until 22:15 (held to 22:15)", "Wednesday: used up, phone restarted, still blocked and held");
        ok(Store.get(ctx).locks.containsKey(EVENING), "the lock is made again after the restart");

        // Strict mode with minutes left across a restart: still held, still counted.
        time(2, 19, 0);
        use(INSTAGRAM, 6 * MIN);
        save();
        restart();
        now("Evening 14 min left until 22:15 (held to 22:15)", "Thursday: 6 minutes used, Curfew restarted");
        ok(Engine.isLocked(ctx, EVENING), "held as before");

        // Switched off before its time, it does nothing; it can't be switched off during it (the screens check isLocked).
        time(3, 18, 0);
        Store.get(ctx).find(EVENING).enabled = false;
        time(3, 19, 30);
        now("", "Friday: switched off before its time, it does nothing");
        ok(use(INSTAGRAM, 30 * MIN) < 0 && !Engine.isLocked(ctx, EVENING), "and counts nothing");
    }

    private static void timesBackToBack() throws Exception {
        System.out.println("Two times back to back, and other schedules around them");
        Schedule s = evening(15);
        s.windows.clear();
        s.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60, 20 * 60 + 30));
        s.windows.add(new Window(ScheduleMath.ALL_DAYS, 20 * 60 + 30, 22 * 60 + 15));
        // An ordinary block of one of the apps in the middle of the first time.
        Schedule dinner = new Schedule();
        dinner.id = "own-dinner";
        dinner.name = "Dinner";
        dinner.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60 + 30, 20 * 60));
        dinner.apps.add(INSTAGRAM);
        // A ready-made schedule never has an allowance, whatever its record says.
        Schedule work = new Schedule();
        work.id = Presets.WORK;
        work.name = "Work";
        work.windows = Presets.windows(Presets.WORK);
        work.apps.add(INSTAGRAM);
        work.limitMinutes = 30;
        Store st = freshPhone(at(0, 14, 0), s, dinner, work);
        st.strict = true;
        now("Work blocks until 19:00 (held to 19:00)", "14:00: Work blocks for its whole time, allowance or not");
        same("Work", blocker(INSTAGRAM), "Instagram is blocked by Work");
        ok(use(INSTAGRAM, 10 * MIN) < 0 && st.usage.isEmpty(), "and nothing is counted");

        time(0, 19, 0);
        now("Evening 15 min left until 20:30 (held to 20:30)", "19:00: the first time, 15 minutes");
        use(INSTAGRAM, 10 * MIN);
        now("Evening 5 min left until 20:30 (held to 20:30)", "10 used");
        time(0, 19, 30);
        now("Dinner blocks until 20:00 (held to 20:00), Evening 5 min left until 20:30 (held to 20:30)", "19:30: Dinner blocks Instagram");
        same("Dinner", blocker(INSTAGRAM), "Instagram is blocked by Dinner");
        ok(use(INSTAGRAM, 10 * MIN) < 0 && usedMs(EVENING) == 10 * MIN, "while it is blocked it is not counted");
        ok(Engine.latestHeld(look().active).schedule.id.equals("own-dinner"), "Settings is locked by Dinner, not by the allowance");
        long after = use(YOUTUBE, 10 * MIN);
        ok(after == 5 * MIN, "YouTube, which Dinner does not block, uses the last 5 minutes");
        time(0, 20, 0);
        now("Evening blocks until 20:30 (held to 20:30)", "20:00: Dinner is over, the allowance is used up until 20:30");
        time(0, 20, 30);
        now("Evening 15 min left until 22:15 (held to 22:15)", "20:30: the second time opens with its own 15 minutes");
        ok(use(INSTAGRAM, 15 * MIN) == 15 * MIN, "and they run out after 15 minutes");
        now("Evening blocks until 22:15 (held to 22:15)", "blocked until 22:15");
    }

    private static void twoAllowances() throws Exception {
        System.out.println("Two schedules with allowances");
        Schedule video = new Schedule();
        video.id = "own-video";
        video.name = "Video";
        video.windows.add(new Window(ScheduleMath.ALL_DAYS, 18 * 60, 23 * 60));
        video.apps.add(YOUTUBE);
        video.limitMinutes = 30;
        freshPhone(at(0, 18, 0), evening(20), video);
        now("Video 30 min left until 23:00", "18:00: only Video is in its time");
        ok(use(INSTAGRAM, 5 * MIN) < 0 && usedMs("own-video") == 0 && usedMs(EVENING) == 0, "Instagram is not one of Video's apps, and Evening has not started");
        time(0, 19, 0);
        now("Evening 20 min left until 22:15, Video 30 min left until 23:00", "19:00: both");
        use(INSTAGRAM, 5 * MIN);
        now("Evening 15 min left until 22:15, Video 30 min left until 23:00", "Instagram counts in Evening only");
        ok(use(YOUTUBE, 20 * MIN) == 15 * MIN, "YouTube counts in both: Evening runs out first");
        now("Evening blocks until 22:15, Video 15 min left until 23:00", "Evening blocks, Video still has 15 minutes");
        same("Evening", blocker(YOUTUBE), "YouTube is blocked by Evening");
        ok(usedMs("own-video") == 15 * MIN, "and no longer counted in Video while it is blocked");
        time(0, 22, 15);
        now("Video 15 min left until 23:00", "22:15: Evening is over, YouTube opens again");
        same("free", blocker(YOUTUBE), "YouTube is free");
        ok(use(YOUTUBE, 20 * MIN) == 15 * MIN, "until Video's last 15 minutes are gone");
        now("Video blocks until 23:00", "then Video blocks until 23:00");
        same("free", blocker(INSTAGRAM), "Instagram, not on Video's list, is free");
    }

    private static void theWholePhone() throws Exception {
        System.out.println("An allowance for the whole phone, except one app");
        Schedule lunch = new Schedule();
        lunch.id = "own-lunch";
        lunch.name = "Lunch";
        lunch.windows.add(new Window(ScheduleMath.WEEKDAYS, 12 * 60, 13 * 60));
        lunch.allowMode = true;
        lunch.apps.add(WHATSAPP);
        lunch.limitMinutes = 10;
        Store st = freshPhone(at(0, 12, 0), lunch);
        st.strict = true;
        now("Lunch 10 min left until 13:00 (held to 13:00)", "12:00: 10 minutes for everything but WhatsApp");
        ok(use(WHATSAPP, 20 * MIN) < 0 && st.usage.isEmpty(), "WhatsApp is not counted");
        ok(use(LAUNCHER, 5 * MIN) < 0 && st.usage.isEmpty(), "nor the home screen");
        use(INSTAGRAM, 4 * MIN);
        use(SETTINGS, 3 * MIN);
        now("Lunch 3 min left until 13:00 (held to 13:00)", "any other app is, Settings too: 7 used");
        ok(use(YOUTUBE, 5 * MIN) == 3 * MIN, "the last 3 run out");
        same("Lunch", blocker(INSTAGRAM), "then every other app is blocked");
        same("Lunch", blocker(SETTINGS), "Settings as well");
        same("free", blocker(WHATSAPP), "WhatsApp stays open");
        same("free", blocker(LAUNCHER), "and the home screen");
        time(0, 13, 0);
        now("", "13:00: over");
        // Saturday is not one of its days.
        time(4, 12, 30);
        now("", "Saturday: not one of its days");
    }

    private static void aNightTime() throws Exception {
        System.out.println("A time that runs past midnight");
        Schedule night = evening(30);
        night.windows.clear();
        night.windows.add(new Window(ScheduleMath.ALL_DAYS, 22 * 60, 2 * 60));
        freshPhone(at(0, 23, 0), night);
        use(INSTAGRAM, 10 * MIN);
        save();
        time(1, 0, 30);
        now("Evening 20 min left until 02:00", "after midnight it is the same time: 20 minutes left");
        use(INSTAGRAM, 20 * MIN);
        now("Evening blocks until 02:00", "used up: blocked until 02:00");
        save();
        restart();
        now("Evening blocks until 02:00", "and after a restart");
        time(1, 2, 0);
        now("", "02:00: over");
        time(1, 22, 0);
        now("Evening 30 min left until Thu 02:00", "the next night starts fresh");
    }

    public static void main(String[] args) throws Exception {
        Engine.clockOverride = CLOCK;
        anEveningWithAnAllowance();
        whatWasUsedIsKept();
        strictMode();
        timesBackToBack();
        twoAllowances();
        theWholePhone();
        aNightTime();
        System.out.println(fails == 0 ? "limit sim: " + checks + " checks passed" : "limit sim: " + fails + " of " + checks + " checks FAILED");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
