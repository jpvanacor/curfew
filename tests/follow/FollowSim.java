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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Follow Orders, end to end, in plain Java: the real Engine, Store, OrdersSync and OrdersLink run against a fake phone
 * (tests/follow/fake) whose clocks, storage and Orders app the simulation controls. See run.sh.
 */
public final class FollowSim {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    /** Tuesday 1 December 2026, 00:00. */
    private static final ZonedDateTime TUE = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZONE);
    private static final String STUDY = Presets.STUDY;
    private static final String NIGHT = Presets.SCREENS_OFF;
    private static final String WORK = Presets.WORK;

    private static final SimClock CLOCK = new SimClock();
    private static Context ctx;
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

    private FollowSim() {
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
    private static void time(long wall) {
        long delta = wall - CLOCK.ms;
        if (delta < 0) {
            throw new IllegalStateException("time only passes forward");
        }
        CLOCK.ms = wall;
        SystemClock.elapsed += delta;
    }

    private static void time(int day, int hour, int minute) {
        time(at(day, hour, minute));
    }

    /** The user changes the phone's clock: only the wall clock moves. */
    private static void userSetsClock(long wall) {
        CLOCK.ms = wall;
    }

    private static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static boolean pulling() throws Exception {
        return field(OrdersSync.class, "pulling").getBoolean(null);
    }

    /** Curfew's process dies and starts again: what is in memory is gone, what was saved is read back. */
    private static void restart() throws Exception {
        field(Store.class, "instance").set(null, null);
        field(OrdersSync.class, "asked").setBoolean(null, true);
        field(OrdersSync.class, "pulling").setBoolean(null, false);
        field(OrdersSync.class, "pulledElapsed").setLong(null, -1);
        field(OrdersSync.class, "settled").setBoolean(null, false);
        field(OrdersSync.class, "parsedFrom").set(null, null);
        field(OrdersSync.class, "firm").set(null, null);
        field(OrdersSync.class, "soft").set(null, null);
        field(OrdersSync.class, "all").set(null, null);
        field(OrdersSync.class, "listener").set(null, null);
        Handler.POSTED.clear();
    }

    /** The phone restarts: the clock since boot starts again and the boot count goes up. */
    private static void reboot() throws Exception {
        restart();
        SystemClock.elapsed = 45_000;
        Settings.Global.bootCount++;
    }

    /** A new phone at this moment, with the three ready-made schedules and one of the user's own. */
    private static Store freshPhone(long wall) throws Exception {
        ctx = new Context();
        restart();
        CLOCK.ms = wall;
        SystemClock.elapsed = 3_600_000L;
        Store st = Store.get(ctx);
        for (String id : Presets.ids()) {
            Schedule s = new Schedule();
            s.id = id;
            s.name = Presets.name(id);
            s.windows = Presets.windows(id);
            s.allowMode = !WORK.equals(id);
            s.apps.add(s.allowMode ? Presets.ORDERS : "com.instagram.android");
            st.schedules.add(s);
        }
        Schedule own = Schedule.newDefault(1);
        own.id = "own-1";
        own.name = "Mornings";
        own.windows.clear();
        own.windows.add(new Window(ScheduleMath.ALL_DAYS, 8 * 60, 8 * 60 + 30));
        st.schedules.add(own);
        st.saveSchedules();
        ctx.packages.providerOwner = Presets.ORDERS;
        return st;
    }

    /** One look at the schedules, as the watcher does, with Orders' answer (if one was asked for) taken in. */
    private static List<Engine.Active> look() throws Exception {
        Engine.active(ctx);
        // The question to Orders runs on its own thread and the answer is posted to the main thread: run it here.
        for (int i = 0; i < 20; i++) {
            Runnable posted = Handler.POSTED.poll(pulling() ? 3000 : 0, TimeUnit.MILLISECONDS);
            if (posted != null) {
                posted.run();
            } else if (!pulling()) {
                break;
            }
        }
        return Engine.active(ctx);
    }

    private static String when(long wall) {
        ZonedDateTime t = Instant.ofEpochMilli(wall).atZone(ZONE);
        ZonedDateTime now = Instant.ofEpochMilli(CLOCK.ms).atZone(ZONE);
        return t.format(DateTimeFormatter.ofPattern(t.toLocalDate().equals(now.toLocalDate()) ? "HH:mm" : "EEE HH:mm", Locale.ENGLISH));
    }

    private static String show(List<Engine.Active> active) {
        StringBuilder sb = new StringBuilder();
        for (Engine.Active a : active) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(a.schedule.name).append(" until ").append(when(a.endsAt));
        }
        return sb.toString();
    }

    private static void running(String expected, String what) throws Exception {
        same(expected, show(look()), what);
    }

    private static String line(String kind, long start, long end) {
        return kind + "|" + start + "|" + end;
    }

    private static String spans(long... times) {
        List<OrdersLink.Span> list = new ArrayList<>();
        for (int i = 0; i < times.length; i += 2) {
            list.add(new OrdersLink.Span(times[i], times[i + 1]));
        }
        return OrdersLink.write(list);
    }

    private static String promised(String id) {
        return OrdersLink.write(Store.get(ctx).promised.get(id));
    }

    private static String saved(String id) {
        return ((FakePrefs) ctx.getSharedPreferences("curfew", 0)).getString("promised." + id, "");
    }

    /** Orders has these hours now and says so, as its message to OrdersReceiver would. */
    private static void ordersSends(long writtenAt, String... lines) {
        ctx.resolver.data = String.join("\n", lines);
        ctx.resolver.at = writtenAt;
        ctx.resolver.mode = "row";
        OrdersSync.changed();
    }

    /** A normal Tuesday and Wednesday as Orders plans them: on purpose not at Curfew's fixed weekly times. */
    private static String[] plan(long workEndsTue, boolean eveningStudy, long nightStartsTue, long nightEndsWed, boolean wedOff) {
        List<String> l = new ArrayList<>();
        l.add(line("N", at(-1, 22, 30), at(-1, 22, 45)));
        l.add(line("N", at(-1, 22, 45), at(0, 7, 0)));
        l.add(line("S", at(0, 9, 0), at(0, 10, 0)));
        l.add(line("W", at(0, 10, 0), at(0, 11, 50)));
        if (workEndsTue > at(0, 13, 0)) {
            l.add(line("W", at(0, 13, 0), workEndsTue));
        }
        if (eveningStudy) {
            l.add(line("S", at(0, 20, 30), at(0, 21, 0)));
        }
        l.add(line("N", nightStartsTue, nightEndsWed));
        if (wedOff) {
            l.add(line("S", at(1, 8, 10), at(1, 11, 0)));
        } else {
            l.add(line("S", at(1, 9, 0), at(1, 10, 0)));
            l.add(line("W", at(1, 10, 0), at(1, 11, 50)));
            l.add(line("W", at(1, 13, 0), at(1, 19, 0)));
        }
        l.add(line("N", at(1, 22, 30), at(2, 7, 0)));
        return l.toArray(new String[0]);
    }

    private static String[] usual() {
        return plan(at(0, 19, 0), true, at(0, 22, 30), at(1, 7, 0), false);
    }

    /** Tuesday marked as a sick day: no study, no work, an early and long night. */
    private static String[] sick() {
        return new String[]{
                line("N", at(-1, 22, 30), at(0, 7, 0)),
                line("N", at(0, 21, 30), at(1, 8, 30)),
                line("S", at(1, 9, 0), at(1, 10, 0)),
                line("W", at(1, 10, 0), at(1, 11, 50)),
                line("W", at(1, 13, 0), at(1, 19, 0)),
                line("N", at(1, 22, 30), at(2, 7, 0)),
        };
    }

    /** The Study schedule as it is kept on the phone: its times, in order. */
    private static String studyTimes() {
        StringBuilder sb = new StringBuilder();
        for (Window w : Store.get(ctx).find(STUDY).windows) {
            sb.append(sb.length() > 0 ? " | " : "").append(w.label());
        }
        return sb.toString();
    }

    /**
     * The Study schedule once came with a Wednesday morning time: 08:45 - 09:00, then 07:25 - 08:30. Since Orders 45
     * the office morning is the user's pick, so it comes with none. A schedule added before that loses its Wednesday
     * morning when Curfew starts, unless its times were changed by hand.
     */
    private static void anInstallFromBeforeTheRoutineChanged() throws Exception {
        System.out.println("A Study schedule added when the office morning still had a fixed time");
        String[] was = {"Wed  08:45 - 09:00", "Wed  07:25 - 08:30"};
        long[] then = {at(1, 8, 50), at(1, 7, 40)};
        for (int v = 0; v < 2; v++) {
            // Wednesday, Follow Orders off: the fixed weekly times count.
            Store st = freshPhone(then[v]);
            st.find(STUDY).windows = Presets.windowsBefore(STUDY).get(v);
            ok(studyTimes().contains(was[v]), "as it came then: " + studyTimes());
            st.saveSchedules();
            restart();
            st = Store.get(ctx);
            ok(!studyTimes().contains("Wed") && st.find(STUDY).windows.size() == 4, "after the update it has no Wednesday morning: " + studyTimes());
            running("", "Wednesday " + when(then[v]) + ": nothing runs, the morning is free to be the gym");
            String kept = ((FakePrefs) ctx.getSharedPreferences("curfew", 0)).getString("schedules", "");
            ok(!kept.contains("\"days\":4,"), "the new times were saved");
            restart();
            Store.get(ctx);
            same(kept, ((FakePrefs) ctx.getSharedPreferences("curfew", 0)).getString("schedules", ""), "and the next start changes nothing");
            ok(Store.get(ctx).schedules.size() == 4 && Store.get(ctx).find("own-1").windows.size() == 1, "the other schedules are as they were");

            // The same install, but its times were changed by hand: left alone.
            st = freshPhone(then[v]);
            List<Window> edited = Presets.windowsBefore(STUDY).get(v);
            edited.get(2).end = 21 * 60;
            st.find(STUDY).windows = edited;
            st.saveSchedules();
            restart();
            ok(studyTimes().contains(was[v]) && studyTimes().contains("20:20 - 21:00"), "a Study schedule changed by hand keeps its times: " + studyTimes());
            running("Study until " + (v == 0 ? "09:00" : "08:30"), "and still runs on Wednesday morning");
        }
    }

    /**
     * The office morning: study unless the gym is picked in Orders, which sends that study as a soft stretch.
     * Curfew blocks during it, and strict mode never holds it.
     */
    private static void theOfficeMorningIsThePick() throws Exception {
        System.out.println("Strict mode, and an office morning that is the user's pick");
        Store st = freshPhone(at(1, 0, 0) + 30_000);
        st.strict = true;
        st.saveStrict();
        st.follow = true;
        st.saveFollow();
        String[] study = {
                line("N", at(0, 22, 15), at(1, 6, 45)),
                line("s", at(1, 7, 25), at(1, 8, 30)),
                line("W", at(1, 10, 0), at(1, 11, 50)),
                line("W", at(1, 13, 0), at(1, 19, 0)),
                line("N", at(1, 22, 15), at(2, 6, 45)),
                line("S", at(2, 9, 0), at(2, 9, 30)),
                line("s", at(2, 9, 30), at(2, 10, 0)),
        };
        List<String> without = new ArrayList<>(java.util.Arrays.asList(study));
        without.remove(1);
        String[] gym = without.toArray(new String[0]);

        ordersSends(at(0, 21, 0), study);
        running("Screens off until 06:45", "Wednesday 00:00: the night runs");
        same("", promised(STUDY), "the soft study is not promised");
        same(spans(at(1, 10, 0), at(1, 11, 50), at(1, 13, 0), at(1, 19, 0)), promised(WORK), "the day's work is");

        time(1, 7, 30);
        List<Engine.Active> active = look();
        same("Study until 08:30", show(active), "07:30: study blocks the phone");
        ok(Engine.heldUntil(active) == 0 && Engine.latestHeld(active) == null && !Engine.isLocked(ctx, STUDY) && !st.locks.containsKey(STUDY),
                "but strict mode holds nothing: no lock, and Settings stays open");

        // He goes to the gym after all, and picks it in Orders (which is never blocked).
        time(1, 7, 40);
        ordersSends(at(1, 7, 40), gym);
        running("", "07:40, the gym picked in Orders: the phone is free at once, in strict mode");
        same("", promised(STUDY), "nothing was left behind in the promise");
        // And changes his mind once more.
        time(1, 7, 50);
        ordersSends(at(1, 7, 50), study);
        active = look();
        same("Study until 08:30", show(active), "07:50, back to study in Orders: blocked again");
        ok(Engine.heldUntil(active) == 0, "still not held");
        restart();
        st = Store.get(ctx);
        running("Study until 08:30", "Curfew restarted: the same");
        time(1, 8, 31);
        running("", "08:31: over");

        // The rest of the day is held as always.
        time(1, 10, 30);
        active = look();
        same("Work until 11:50", show(active), "10:30: work");
        ok(Engine.heldUntil(active) == at(1, 11, 50) && Engine.isLocked(ctx, WORK) && st.locks.containsKey(WORK), "held until 11:50");
        ordersSends(at(1, 10, 31), line("N", at(1, 22, 15), at(2, 6, 45)));
        running("Work until 11:50", "Orders drops today's work: it stays");

        // Thursday: a firm half hour of study, then a soft one right after it.
        ordersSends(at(1, 12, 0), study);
        time(2, 9, 10);
        active = look();
        same("Study until 10:00", show(active), "Thursday 09:10: study runs to the end of both");
        ok(Engine.heldUntil(active) == at(2, 9, 30) && Engine.isLocked(ctx, STUDY), "held to 09:30, the end of the firm part");
        time(2, 9, 40);
        active = look();
        same("Study until 10:00", show(active), "09:40: the soft part runs");
        ok(Engine.heldUntil(active) == 0 && !Engine.isLocked(ctx, STUDY), "and nothing is held any more");
        ordersSends(at(2, 9, 41), line("N", at(2, 22, 15), at(3, 6, 45)));
        running("", "Orders drops it: free");

        // Without strict mode a soft stretch is like any other.
        st.strict = false;
        st.saveStrict();
        ordersSends(at(2, 9, 45), line("s", at(2, 9, 30), at(2, 10, 0)));
        running("Study until 10:00", "strict mode off: the soft stretch blocks all the same");
    }

    public static void main(String[] args) throws Exception {
        Engine.clockOverride = CLOCK;
        withoutStrictMode();
        strictDay();
        clockChangedDuringAStrictBlock();
        anInstallFromBeforeTheRoutineChanged();
        theOfficeMorningIsThePick();
        if (!Handler.POSTED.isEmpty()) {
            fails++;
            System.out.println("  FAIL something was left waiting for the main thread");
        }
        System.out.println(fails == 0 ? "follow sim: " + checks + " checks passed" : "follow sim: " + fails + " of " + checks + " checks FAILED");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static void withoutStrictMode() throws Exception {
        System.out.println("Follow Orders without strict mode");
        Store st = freshPhone(at(0, 6, 50));
        ordersSends(at(0, 6, 0), usual());

        // Follow is off: the fixed weekly times, and Orders is not even asked.
        running("", "06:50, follow off: the weekly night ended at 06:45");
        ok(ctx.resolver.asks == 0 && st.ordersAt == 0, "follow off: Orders is not asked");

        st.follow = true;
        st.saveFollow();
        OrdersSync.changed();
        int looksBefore = WatchService.looks;
        running("Screens off until 07:00", "06:50, follow on: Orders' night runs to 07:00");
        ok(ctx.resolver.asks == 1 && st.ordersAt == at(0, 6, 0), "follow on: Orders was asked once and its hours kept");
        ok(WatchService.looks > looksBefore, "new hours make the watcher look again");
        ok(ctx.resolver.closed == 1, "the answer was closed");

        time(0, 8, 10);
        running("Mornings until 08:30", "08:10: the user's own schedule keeps its own times");
        time(0, 8, 50);
        running("", "08:50: the weekly study time has started, Orders' has not");
        time(0, 9, 30);
        running("Study until 10:00", "09:30: study by Orders' hours");
        same(spans(at(0, 9, 0), at(0, 10, 0), at(0, 20, 30), at(0, 21, 0)), promised(STUDY), "what is left of today's study");
        same(promised(STUDY), saved(STUDY), "and it is saved");
        ok(ctx.resolver.asks == 1, "Orders is not asked again at every look");

        time(0, 14, 0);
        running("Work until 19:00", "14:00: work by Orders' hours");
        ok(ctx.resolver.asks == 2, "more than six hours since the last answer: Curfew asked again by itself (asked " + ctx.resolver.asks + " times)");
        ordersSends(at(0, 14, 0), plan(at(0, 17, 0), false, at(0, 22, 30), at(1, 7, 0), false));
        running("Work until 17:00", "14:00: Orders shortens work, and without strict mode Curfew follows");
        same("", promised(STUDY), "the evening study Orders dropped is gone");
        ok(ctx.resolver.asks == 3, "Orders was asked because it said its hours changed");
        ordersSends(at(0, 14, 5), usual());
        running("Work until 19:00", "14:00: and back");

        time(0, 19, 50);
        running("", "19:50: nothing runs");
        ok(ctx.resolver.asks == 4, "less than six hours since the last answer: not asked");
        // Later, with no message from Orders: Curfew asks by itself after six hours.
        time(0, 20, 40);
        running("Study until 21:00", "20:40: evening study");
        ok(ctx.resolver.asks == 5, "after six hours Curfew asks again by itself (asked " + ctx.resolver.asks + " times)");

        // Another app answers for Orders' address: not believed, not even asked.
        time(0, 21, 10);
        String kept = st.ordersData;
        ctx.packages.providerOwner = "evil.app";
        ordersSends(at(0, 21, 5), line("S", at(0, 0, 0), at(0, 14, 0)), line("S", at(0, 14, 0), at(1, 4, 0)));
        running("", "21:10: another app's hours are ignored");
        ok(ctx.resolver.asks == 5 && kept.equals(st.ordersData), "the other app was not asked and nothing was kept from it");

        // Orders itself, but the answer is no good.
        ctx.packages.providerOwner = Presets.ORDERS;
        for (String mode : new String[]{"throw", "null", "empty"}) {
            ordersSends(at(0, 21, 6), line("S", at(0, 0, 0), at(0, 14, 0)));
            ctx.resolver.mode = mode;
            running("", "21:10: an answer of the kind \"" + mode + "\" changes nothing");
            ok(kept.equals(st.ordersData), "nothing kept from \"" + mode + "\"");
        }
        ordersSends(0, line("S", at(0, 21, 0), at(0, 22, 0)));
        running("", "21:10: hours with no time of writing are not used");
        ordersSends(at(0, 21, 7));
        ctx.resolver.data = null;
        running("", "21:10: an empty answer is not used");
        ok(kept.equals(st.ordersData) && st.ordersAt == at(0, 14, 5), "the last good hours are still the ones in use");

        ordersSends(at(0, 21, 0), usual());
        time(0, 22, 40);
        running("Screens off until Wed 07:00", "22:40: the night by Orders' hours");

        // Orders is gone from the phone. Its hours are used for six days, then the fixed weekly times come back.
        ctx.packages.providerOwner = null;
        time(6, 20, 30);
        running("", "Monday 20:30, hours 5 days and 23.5 hours old: still Orders' (it has nothing then), not the weekly 20:20 study");
        time(6, 21, 1);
        running("", "Monday 21:01: the hours are too old now, and no weekly time runs at this minute");
        ok(!OrdersSync.hasOrders(st, CLOCK.ms), "the hours are no longer in use");
        time(6, 22, 20);
        running("Screens off until Tue 06:45", "Monday 22:20: the fixed weekly night");

        // Orders is back with new hours.
        ctx.packages.providerOwner = Presets.ORDERS;
        ordersSends(at(6, 22, 20), line("N", at(6, 22, 30), at(7, 7, 0)));
        time(6, 22, 26);
        running("", "Monday 22:26: Orders' night starts at 22:30");
        time(6, 22, 31);
        running("Screens off until Tue 07:00", "Monday 22:31: and runs to 07:00");

        // A schedule switched off does not run, and following can be switched off again.
        Schedule night = st.find(NIGHT);
        night.enabled = false;
        st.saveSchedules();
        running("", "the night switched off");
        same("", promised(NIGHT), "nothing is promised for a schedule that is off");
        night.enabled = true;
        st.saveSchedules();
        running("Screens off until Tue 07:00", "and on again");
        st.follow = false;
        st.saveFollow();
        running("Screens off until Tue 06:45", "follow off: back to the fixed weekly night");
    }

    private static void strictDay() throws Exception {
        System.out.println("A day in strict mode");
        Store st = freshPhone(at(0, 0, 0) + 30_000);
        st.strict = true;
        st.saveStrict();
        st.follow = true;
        st.saveFollow();
        ordersSends(at(-1, 21, 0), usual());

        running("Screens off until 07:00", "00:00: last night's block runs");
        same(spans(at(0, 9, 0), at(0, 10, 0), at(0, 20, 30), at(0, 21, 0)), promised(STUDY), "today's study is promised");
        same(spans(at(0, 10, 0), at(0, 11, 50), at(0, 13, 0), at(0, 19, 0)), promised(WORK), "today's work is promised");
        same(spans(at(-1, 22, 30), at(0, 7, 0), at(0, 22, 30), at(1, 7, 0)), promised(NIGHT), "last night and tonight are promised");
        ok(Engine.isLocked(ctx, NIGHT) && !Engine.isLocked(ctx, STUDY), "the running block is locked, the others not yet");

        // 07:30: the day is marked sick in Orders.
        time(0, 7, 30);
        ordersSends(at(0, 7, 30), sick());
        running("", "07:30: nothing runs");
        same(spans(at(0, 9, 0), at(0, 10, 0), at(0, 20, 30), at(0, 21, 0)), promised(STUDY), "study stays promised though Orders dropped it");
        same(spans(at(0, 10, 0), at(0, 11, 50), at(0, 13, 0), at(0, 19, 0)), promised(WORK), "work stays promised though Orders dropped it");
        same(spans(at(0, 21, 30), at(1, 8, 30)), promised(NIGHT), "the night got longer at both ends");
        same(promised(WORK), saved(WORK), "the promise is saved");

        time(0, 9, 30);
        running("Study until 10:00", "09:30: the dropped study block runs all the same");
        ok(Engine.isLocked(ctx, STUDY), "and is locked");

        time(0, 9, 40);
        restart();
        st = Store.get(ctx);
        ok(st.strict && st.follow && st.schedules.size() == 4 && st.ordersAt == at(0, 7, 30), "after Curfew restarts, everything is read back");
        running("Study until 10:00", "09:40, Curfew restarted: still running");

        time(0, 9, 45);
        reboot();
        st = Store.get(ctx);
        running("Study until 10:00", "09:45, phone restarted: still running");
        ok(st.lockBoot == Settings.Global.bootCount && st.locks.containsKey(STUDY), "and locked again on the new boot");

        time(0, 10, 30);
        running("Work until 11:50", "10:30: the dropped work block runs");
        time(0, 12, 0);
        running("", "12:00: lunch");
        time(0, 13, 30);
        running("Work until 19:00", "13:30: work to its usual end");

        // 15:00: not sick after all, and the work timer says 19:40.
        time(0, 15, 0);
        ordersSends(at(0, 15, 0), plan(at(0, 19, 40), true, at(0, 22, 30), at(1, 7, 0), false));
        running("Work until 19:40", "15:00: work got longer");
        same(spans(at(0, 21, 30), at(1, 8, 30)), promised(NIGHT), "the long night promised this morning stays");

        // 16:30: the timer is stopped by hand, Orders says work ended at 16:00.
        time(0, 16, 30);
        ordersSends(at(0, 16, 30), plan(at(0, 16, 0), true, at(0, 22, 30), at(1, 7, 0), false));
        running("Work until 19:40", "16:30: work does not get shorter today");

        // 18:00: tomorrow becomes a day off in Orders. That is a change for another day: it will count.
        time(0, 18, 0);
        ordersSends(at(0, 18, 0), plan(at(0, 16, 0), true, at(0, 22, 30), at(1, 7, 0), true));
        running("Work until 19:40", "18:00: today is as it was");

        time(0, 19, 30);
        running("Work until 19:40", "19:30");
        time(0, 19, 45);
        running("", "19:45: work is over");
        time(0, 20, 40);
        running("Study until 21:00", "20:40: evening study");
        time(0, 21, 40);
        running("Screens off until Wed 08:30", "21:40: the night started at 21:30, as promised this morning");

        // Midnight: Wednesday's promise is what Orders says now, with the day off.
        time(at(1, 0, 0) + 30_000);
        running("Screens off until 08:30", "Wednesday 00:00: the night runs on");
        same("", promised(WORK), "no work is promised for the day off");
        same(spans(at(1, 8, 10), at(1, 11, 0)), promised(STUDY), "Wednesday's study");
        same(spans(at(0, 21, 30), at(1, 8, 30), at(1, 22, 30), at(2, 7, 0)), promised(NIGHT), "the running night and the next one");

        time(1, 7, 30);
        running("Screens off until 08:30", "Wednesday 07:30: Orders says the night ended at 07:00, the promise says 08:30");
        time(1, 8, 40);
        running("Study until 11:00", "Wednesday 08:40: the day off's long study");
        time(1, 11, 30);
        running("", "Wednesday 11:30: the weekly work time would run, but Orders has a day off");

        // Nothing runs, so strict mode can be turned off. From then on shorter hours count at once.
        st.strict = false;
        st.saveStrict();
        ordersSends(at(1, 11, 35), line("N", at(1, 23, 30), at(2, 7, 0)));
        time(1, 22, 40);
        running("", "Wednesday 22:40, strict off: the later night Orders sent is followed");
        time(1, 23, 40);
        running("Screens off until Thu 07:00", "Wednesday 23:40");
    }

    private static void clockChangedDuringAStrictBlock() throws Exception {
        System.out.println("The phone's clock is changed during a strict block");
        Store st = freshPhone(at(0, 13, 30));
        st.strict = true;
        st.saveStrict();
        st.follow = true;
        st.saveFollow();
        ordersSends(at(0, 6, 0), usual());
        running("Work until 19:00", "13:30: work runs");
        userSetsClock(at(0, 19, 30));
        List<Engine.Active> active = look();
        ok(Engine.find(active, WORK) != null && Engine.isLocked(ctx, WORK), "clock set to 19:30: work is still blocked and locked");
        same("Work until Wed 01:00", show(active), "it keeps the five and a half hours it had left");
        userSetsClock(at(0, 13, 30));
        running("Work until 19:00", "clock set back: work to 19:00");
        ok(st.locks.containsKey(WORK), "the lock is there");
    }
}
