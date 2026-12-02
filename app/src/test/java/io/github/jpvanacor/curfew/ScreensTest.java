package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.shadows.ShadowWindowManagerImpl;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * The real screens and the real watcher on a simulated phone (Robolectric: Android's own code, running on the JVM).
 * The other tests check the rules; this checks what they can't: that the screens build and say the right thing, that
 * the editor saves, and that the watcher counts time and covers apps.
 * It runs with the unit tests in the build, and without the Android build tools through tests/screens/run.sh.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ScreensTest {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    /** Tuesday 1 December 2026, 00:00. */
    private static final ZonedDateTime TUE = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZONE);
    private static final long SEC = 1_000L;
    private static final long MIN = 60_000L;
    private static final String EVENING = "own-evening";
    private static final String INSTAGRAM = "com.instagram.android";
    private static final String YOUTUBE = "com.google.android.youtube";
    private static final String WHATSAPP = "com.whatsapp";
    private static final String HOME = "com.example.launcher";
    private static final String SETTINGS = "com.android.settings";

    /** Under Robolectric the phone has one clock: the wall clock and the clock since boot are the same number. */
    private static final Clock PHONE = new Clock() {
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
            return Instant.ofEpochMilli(SystemClock.uptimeMillis());
        }
    };

    private Application app;
    private Store st;
    private TimeZone zoneBefore;

    private static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Before
    public void aNewPhone() throws Exception {
        zoneBefore = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE));
        app = RuntimeEnvironment.getApplication();
        // The app's classes outlive one test: start each from nothing.
        field(Store.class, "instance").set(null, null);
        field(WatchService.class, "instance").set(null, null);
        field(Engine.class, "essentials").set(null, null);
        field(OrdersSync.class, "asked").setBoolean(null, true);
        field(OrdersSync.class, "pulling").setBoolean(null, false);
        field(OrdersSync.class, "pulledElapsed").setLong(null, -1);
        field(OrdersSync.class, "settled").setBoolean(null, false);
        field(OrdersSync.class, "listener").set(null, null);
        Engine.clockOverride = PHONE;
        ShadowSettings.set24HourTimeFormat(true);
        // The two permissions: Display over other apps, and Usage access.
        ShadowSettings.setCanDrawOverlays(true);
        AppOpsManager ops = (AppOpsManager) app.getSystemService(Context.APP_OPS_SERVICE);
        Shadows.shadowOf(ops).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.getPackageName(), AppOpsManager.MODE_ALLOWED);
        time(0, 12, 0);
        assertTrue("both permissions are granted on the test phone", Permissions.ready(app));
        st = Store.get(app);
    }

    @After
    public void restore() {
        Engine.clockOverride = null;
        TimeZone.setDefault(zoneBefore);
    }

    // ---- the phone ----

    private static long at(int day, int hour, int minute) {
        return TUE.plusDays(day).plusHours(hour).plusMinutes(minute).toInstant().toEpochMilli();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** Time passes, and everything waiting on the main thread for a moment in that stretch runs at its moment. */
    private static void pass(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static void time(int day, int hour, int minute) {
        long to = at(day, hour, minute);
        long now = SystemClock.uptimeMillis();
        if (now < 1_000_000) {
            assertTrue(SystemClock.setCurrentTimeMillis(to));
        } else {
            assertTrue("time only passes forward", to >= now);
            pass(to - now);
        }
    }

    /** This app comes to the front, as the phone's usage log tells it. */
    private void front(String pkg) {
        UsageStatsManager usm = (UsageStatsManager) app.getSystemService(Context.USAGE_STATS_SERVICE);
        Shadows.shadowOf(usm).addEvent(pkg, SystemClock.uptimeMillis(), UsageEvents.Event.MOVE_TO_FOREGROUND);
    }

    private Schedule evening(int limit) {
        Schedule s = new Schedule();
        s.id = EVENING;
        s.name = "Evening";
        s.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60, 22 * 60 + 15));
        s.apps.add(INSTAGRAM);
        s.apps.add(YOUTUBE);
        s.limitMinutes = limit;
        return s;
    }

    private void keep(Schedule... schedules) {
        for (Schedule s : schedules) {
            st.schedules.add(s);
        }
        st.saveSchedules();
    }

    private long used(String id) {
        long total = 0;
        if (st.usage.get(id) != null) {
            for (long v : st.usage.get(id).values()) {
                total += v;
            }
        }
        return total;
    }

    // ---- reading a screen ----

    private static <T extends View> void collect(View v, Class<T> type, List<T> out) {
        if (type.isInstance(v)) {
            out.add(type.cast(v));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                collect(g.getChildAt(i), type, out);
            }
        }
    }

    private static <T extends View> List<T> all(View root, Class<T> type) {
        List<T> out = new ArrayList<>();
        collect(root, type, out);
        return out;
    }

    private static List<String> texts(View root) {
        List<String> out = new ArrayList<>();
        for (TextView t : all(root, TextView.class)) {
            out.add(t.getText().toString());
        }
        return out;
    }

    private static View root(Activity a) {
        return a.findViewById(android.R.id.content);
    }

    private static List<String> screen(Activity a) {
        return texts(root(a));
    }

    private static void has(List<String> texts, String line) {
        assertTrue("expected the line [" + line + "] in " + texts, texts.contains(line));
    }

    private static void hasPart(List<String> texts, String part) {
        for (String t : texts) {
            if (t.contains(part)) {
                return;
            }
        }
        fail("expected [" + part + "] somewhere in " + texts);
    }

    private static void lacksPart(List<String> texts, String part) {
        for (String t : texts) {
            assertFalse("did not expect [" + part + "], found [" + t + "]", t.contains(part));
        }
    }

    private static Button button(Activity a, String text) {
        for (Button b : all(root(a), Button.class)) {
            if (text.contentEquals(b.getText()) && !(b instanceof Switch) && !(b instanceof RadioButton)) {
                return b;
            }
        }
        throw new AssertionError("no button [" + text + "] in " + screen(a));
    }

    /** The card of a schedule on the main screen: the box that holds its name and opens the editor. */
    private static View card(Activity a, String name) {
        for (TextView t : all(root(a), TextView.class)) {
            if (name.contentEquals(t.getText()) && t.getParent() != null && t.getParent().getParent() instanceof View) {
                View box = (View) t.getParent().getParent();
                if (box.hasOnClickListeners()) {
                    return box;
                }
            }
        }
        throw new AssertionError("no card [" + name + "] in " + screen(a));
    }

    /** The main screen as it is drawn now. It redraws itself every 20 seconds while open. */
    private List<String> redrawn(ActivityController<MainActivity> c) {
        c.pause().resume();
        idle();
        return screen(c.get());
    }

    private static EditText numberField(Activity a) {
        for (EditText e : all(root(a), EditText.class)) {
            if ((e.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER) {
                return e;
            }
        }
        return null;
    }

    private Intent nextScreen() {
        return Shadows.shadowOf(app).getNextStartedActivity();
    }

    private void forgetStarted() {
        while (Shadows.shadowOf(app).getNextStartedActivity() != null) {
            // Drop what was started before.
        }
    }

    // ---- the main screen ----

    @Test
    public void theMainScreenFollowsAnAllowanceThroughItsTime() {
        keep(evening(20));
        time(0, 18, 50);
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        List<String> t = screen(c.get());
        has(t, "Evening");
        has(t, "Every day  19:00 - 22:15");
        has(t, "Allows 20 min of 2 apps in each time, then blocks");
        lacksPart(t, "Running now");
        lacksPart(t, "left");

        time(0, 19, 0);
        t = redrawn(c);
        has(t, "Running now");
        has(t, "Evening: 20 min left until 22:15");
        has(t, "20 min left of 20 min, until 22:15");
        lacksPart(t, "(locked");

        assertFalse(Engine.count(app, Engine.look(app).metered, INSTAGRAM, 5 * MIN));
        t = redrawn(c);
        has(t, "Evening: 15 min left until 22:15");
        has(t, "15 min left of 20 min, until 22:15");

        assertTrue(Engine.count(app, Engine.look(app).metered, YOUTUBE, 15 * MIN));
        t = redrawn(c);
        has(t, "Evening until 22:15 (allowance used up)");
        has(t, "Allowance used up: blocked until 22:15");
        lacksPart(t, "min left");

        // Without strict mode the card opens the editor even now.
        forgetStarted();
        card(c.get(), "Evening").performClick();
        Intent editor = nextScreen();
        assertNotNull(editor);
        assertEquals(ScheduleActivity.class.getName(), editor.getComponent().getClassName());
        assertEquals(EVENING, editor.getStringExtra(ScheduleActivity.EXTRA_ID));

        time(0, 22, 15);
        t = redrawn(c);
        lacksPart(t, "Running now");
        lacksPart(t, "Allowance used up");
        has(t, "Allows 20 min of 2 apps in each time, then blocks");
    }

    @Test
    public void strictModeHoldsAnAllowanceOnTheMainScreen() {
        keep(evening(20));
        st.strict = true;
        st.saveStrict();
        time(0, 18, 50);
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        List<String> t = screen(c.get());
        has(t, "On");
        hasPart(t, "A schedule with an allowance locks for the whole of its time");

        time(0, 19, 0);
        t = redrawn(c);
        has(t, "On, locked");
        has(t, "Locked until 22:15: a schedule with an allowance is in its time, so it and this switch can't be changed. "
                + "Settings and the app installer stay open while minutes are left.");
        has(t, "20 min left of 20 min, until 22:15 (locked)");

        // The card does not open, the schedule can't be switched off, strict mode can't be switched off.
        forgetStarted();
        card(c.get(), "Evening").performClick();
        assertNull(nextScreen());
        assertEquals("Locked by strict mode until 22:15.", ShadowToast.getTextOfLatestToast());
        List<Switch> switches = all(root(c.get()), Switch.class);
        assertEquals("strict, follow and one schedule", 3, switches.size());
        switches.get(2).performClick();
        idle();
        assertEquals("This schedule is running in strict mode. You can turn it off after it ends.", ShadowToast.getTextOfLatestToast());
        assertTrue(st.find(EVENING).enabled);
        all(root(c.get()), Switch.class).get(0).performClick();
        idle();
        assertEquals("Strict mode stays on until 22:15.", ShadowToast.getTextOfLatestToast());
        assertTrue(st.strict);

        // Used up: now it is a block, and Settings is locked with it.
        assertTrue(Engine.count(app, Engine.look(app).metered, INSTAGRAM, 20 * MIN));
        t = redrawn(c);
        has(t, "On, locked");
        has(t, "Locked until 22:15. Running schedules, this switch, Settings and the app installer unlock when the block ends.");
        has(t, "Allowance used up: blocked until 22:15 (locked)");
        forgetStarted();
        card(c.get(), "Evening").performClick();
        assertNull(nextScreen());

        // When its time is over everything opens again.
        time(0, 22, 15);
        t = redrawn(c);
        has(t, "On");
        card(c.get(), "Evening").performClick();
        assertNotNull(nextScreen());
        all(root(c.get()), Switch.class).get(0).performClick();
        idle();
        assertFalse(st.strict);
    }

    @Test
    public void theMainScreenWithTheReadyMadeSchedulesStrictModeAndFollowOrders() {
        time(0, 12, 30);
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        has(screen(c.get()), "Ready-made from Orders");
        // Add the three ready-made schedules.
        for (int i = 0; i < 3; i++) {
            button(c.get(), "Add").performClick();
            idle();
        }
        assertEquals(3, st.schedules.size());
        assertNotNull(st.find(Presets.STUDY));
        assertNotNull(st.find(Presets.SCREENS_OFF));
        assertNotNull(st.find(Presets.WORK));
        List<String> t = screen(c.get());
        lacksPart(t, "Ready-made from Orders");
        has(t, "Blocks the whole phone except 1 app");
        // Strict mode on, through its question.
        all(root(c.get()), Switch.class).get(0).performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Turn on strict mode?", Shadows.shadowOf(d).getTitle().toString());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(st.strict);
        // Follow Orders on, through its question. Orders is not on this phone, so the fixed weekly times stay in use.
        all(root(c.get()), Switch.class).get(1).performClick();
        idle();
        d = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Follow Orders?", Shadows.shadowOf(d).getTitle().toString());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(st.follow);
        t = redrawn(c);
        hasPart(t, "Orders hasn't sent its hours yet");
        has(t, "Orders hasn't sent its hours: these fixed times are in use.");
        // 14:00 on a Tuesday: Work runs and is held; its card does not open.
        time(0, 14, 0);
        t = redrawn(c);
        has(t, "Work until 19:00");
        has(t, "Running until 19:00 (locked)");
        has(t, "On, locked");
        forgetStarted();
        card(c.get(), "Work").performClick();
        assertNull(nextScreen());
        assertEquals("Locked by strict mode until 19:00.", ShadowToast.getTextOfLatestToast());
        // 23:00: the night.
        time(0, 23, 0);
        t = redrawn(c);
        has(t, "Screens off until Wednesday 06:45");
        // Wednesday 07:00: nothing runs, everything opens.
        time(1, 7, 0);
        t = redrawn(c);
        lacksPart(t, "Running now");
        has(t, "On");
        card(c.get(), "Work").performClick();
        assertNotNull(nextScreen());
    }

    // ---- the editor ----

    private ActivityController<ScheduleActivity> edit(String id) {
        Intent i = new Intent(app, ScheduleActivity.class);
        if (id != null) {
            i.putExtra(ScheduleActivity.EXTRA_ID, id);
        }
        ActivityController<ScheduleActivity> c = Robolectric.buildActivity(ScheduleActivity.class, i).setup();
        idle();
        return c;
    }

    @Test
    public void theEditorShowsAndSavesAnAllowance() {
        keep(evening(20));
        ActivityController<ScheduleActivity> c = edit(EVENING);
        List<String> t = screen(c.get());
        has(t, "Edit schedule");
        has(t, "Allowance");
        EditText limit = numberField(c.get());
        assertNotNull(limit);
        assertEquals("20", limit.getText().toString());
        hasPart(t, "In each time the apps can be used for 20 min, all of them together.");
        lacksPart(t, "Note:");

        limit.setText("200");
        hasPart(screen(c.get()), "Note: 19:00 - 22:15 is not longer than the allowance, so nothing is ever blocked in it.");
        limit.setText("");
        hasPart(screen(c.get()), "0 or empty: no allowance, blocked for the whole of each time.");
        limit.setText("30");
        hasPart(screen(c.get()), "can be used for 30 min");

        button(c.get(), "Save").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals(30, st.find(EVENING).limitMinutes);
        assertTrue(app.getSharedPreferences("curfew", 0).getString("schedules", "").contains("\"limit\":30"));
        assertNull(ShadowAlertDialog.getLatestAlertDialog());

        // Emptied, it is an ordinary block again.
        c = edit(EVENING);
        numberField(c.get()).setText("");
        button(c.get(), "Save").performClick();
        idle();
        assertEquals(0, st.find(EVENING).limitMinutes);
        assertFalse(st.find(EVENING).limited());
    }

    @Test
    public void whatWasTypedSurvivesTheScreenBeingRebuilt() {
        keep(evening(20));
        ActivityController<ScheduleActivity> c = edit(EVENING);
        numberField(c.get()).setText("45");
        c.recreate();
        idle();
        assertEquals("45", numberField(c.get()).getText().toString());
        assertEquals("not saved yet", 20, st.find(EVENING).limitMinutes);
    }

    @Test
    public void aReadyMadeScheduleHasNoAllowanceField() {
        Schedule work = Presets.build(app, Presets.WORK);
        work.apps.add(INSTAGRAM);
        work.limitMinutes = 30;
        keep(work);
        time(0, 20, 0);
        ActivityController<ScheduleActivity> c = edit(Presets.WORK);
        has(screen(c.get()), "The ready-made schedules block for the whole of their times. For an allowance, add a schedule of your own.");
        assertNull(numberField(c.get()));
        button(c.get(), "Save").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertFalse(st.find(Presets.WORK).limited());
        // On the main screen it reads as a block.
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        has(screen(main.get()), "Blocks 1 app");
    }

    @Test
    public void aNewScheduleCanHaveAnAllowance() {
        time(0, 13, 0);
        ActivityController<ScheduleActivity> c = edit(null);
        List<String> t = screen(c.get());
        has(t, "New schedule");
        has(t, "Weekdays");
        has(t, "08:00 - 12:00");
        // Nothing chosen yet: it asks for an app.
        numberField(c.get()).setText("15");
        button(c.get(), "Create schedule").performClick();
        idle();
        assertEquals("Choose at least one app to block.", ShadowToast.getTextOfLatestToast());
        assertTrue(st.schedules.isEmpty());
        // The whole phone, with 15 minutes in each time.
        for (RadioButton r : all(root(c.get()), RadioButton.class)) {
            if ("The whole phone, except the apps I choose".contentEquals(r.getText())) {
                r.performClick();
            }
        }
        button(c.get(), "Create schedule").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals(1, st.schedules.size());
        Schedule s = st.schedules.get(0);
        assertTrue(s.allowMode);
        assertEquals(15, s.limitMinutes);
        assertTrue(s.limited());
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        has(screen(main.get()), "Allows 15 min of the whole phone in each time, then blocks");
    }

    @Test
    public void strictModeWarnsBeforeSavingAScheduleWhoseTimeIsRunning() {
        st.strict = true;
        st.saveStrict();
        time(1, 9, 0);
        ActivityController<ScheduleActivity> c = edit(null);
        for (RadioButton r : all(root(c.get()), RadioButton.class)) {
            if ("The whole phone, except the apps I choose".contentEquals(r.getText())) {
                r.performClick();
            }
        }
        numberField(c.get()).setText("15");
        button(c.get(), "Create schedule").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertEquals("This starts now", Shadows.shadowOf(d).getTitle().toString());
        assertEquals("Strict mode is on and one of this schedule's times is running, so it will be locked until 12:00. "
                + "You won't be able to change or delete it before then.", Shadows.shadowOf(d).getMessage().toString());
        assertTrue("nothing is saved before the answer", st.schedules.isEmpty());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals(1, st.schedules.size());
        String id = st.schedules.get(0).id;
        assertTrue(Engine.isLocked(app, id));
        // And from now its editor does not open.
        ActivityController<ScheduleActivity> again = edit(id);
        assertTrue(again.get().isFinishing());
        assertEquals("This schedule is running in strict mode. You can edit it after it ends.", ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void timesThatCoverTheWholeWeekAreAskedAbout() {
        Schedule all = evening(30);
        all.windows.clear();
        all.windows.add(new Window(ScheduleMath.ALL_DAYS, 6 * 60, 6 * 60));
        keep(all);
        ActivityController<ScheduleActivity> c = edit(EVENING);
        numberField(c.get()).setText("40");
        button(c.get(), "Save").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertEquals("These times cover the whole week", Shadows.shadowOf(d).getTitle().toString());
        assertEquals("not saved yet", 30, st.find(EVENING).limitMinutes);
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        assertFalse(c.get().isFinishing());
        assertEquals(30, st.find(EVENING).limitMinutes);
        button(c.get(), "Save").performClick();
        idle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals(40, st.find(EVENING).limitMinutes);
    }

    // ---- the watcher ----

    private ServiceController<WatchService> watcher() {
        ServiceController<WatchService> c = Robolectric.buildService(WatchService.class).create().startCommand(0, 0);
        idle();
        assertTrue(WatchService.isRunning());
        return c;
    }

    private String notice() {
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification n = Shadows.shadowOf(nm).getNotification(1);
        assertNotNull("the watcher's notification is up", n);
        return String.valueOf(n.extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    /** What covers the screen now: the lines of the cover, or nothing. */
    private List<String> cover() {
        ShadowWindowManagerImpl wm = Shadow.extract(app.getSystemService(Context.WINDOW_SERVICE));
        List<String> out = new ArrayList<>();
        for (View v : wm.getViews()) {
            out.addAll(texts(v));
        }
        return out;
    }

    private boolean wentHome() {
        boolean home = false;
        Intent i;
        while ((i = Shadows.shadowOf(app).getNextStartedActivity()) != null) {
            home |= Intent.ACTION_MAIN.equals(i.getAction()) && i.hasCategory(Intent.CATEGORY_HOME);
        }
        return home;
    }

    @Test
    public void theWatcherCountsTimeOnTheAppsAndCoversThemWhenItRunsOut() {
        keep(evening(3));
        time(0, 18, 58);
        ServiceController<WatchService> c = watcher();
        assertEquals("No block running", notice());
        front(INSTAGRAM);
        pass(MIN);
        assertEquals("before its time nothing is counted", 0, used(EVENING));
        assertTrue(cover().isEmpty());

        // 19:00. The watcher looks every 15 seconds while nothing runs, so it notices within that.
        time(0, 19, 0);
        pass(15 * SEC);
        assertEquals("Evening: 3 min left", notice());
        long before = used(EVENING);
        assertTrue("at most the 15 seconds since 19:00 are counted so far: " + before, before <= 15 * SEC);

        // A minute in the app is a minute counted (the looks are 600 ms apart).
        pass(MIN);
        assertEquals(MIN, used(EVENING) - before);
        assertTrue(cover().isEmpty());
        assertFalse(wentHome());

        // Another app in front: nothing is counted.
        long sofar = used(EVENING);
        front(WHATSAPP);
        pass(MIN);
        assertEquals(sofar, used(EVENING));

        // Back in it, but the phone is locked: nothing is counted.
        front(INSTAGRAM);
        KeyguardManager km = (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
        Shadows.shadowOf(km).setKeyguardLocked(true);
        pass(MIN);
        assertEquals(sofar, used(EVENING));
        Shadows.shadowOf(km).setKeyguardLocked(false);

        // The screen goes off with the app in front: nothing is counted, and what was used is written.
        pass(2 * SEC);
        sofar = used(EVENING);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        idle();
        pass(5 * MIN);
        assertEquals(sofar, used(EVENING));
        assertTrue(app.getSharedPreferences("curfew", 0).getString("usage", "").contains(EVENING));
        app.sendBroadcast(new Intent(Intent.ACTION_USER_PRESENT));
        idle();
        assertEquals("the screen coming back on adds nothing by itself", sofar, used(EVENING));

        // The rest of the 3 minutes, in the other app of the schedule.
        front(YOUTUBE);
        long left = 3 * MIN - used(EVENING);
        assertTrue(left > MIN && left < 2 * MIN);
        pass(left - 2 * SEC);
        assertTrue("not used up yet", cover().isEmpty());
        assertEquals("Evening: less than 1 min left", notice());
        pass(4 * SEC);
        assertEquals(3 * MIN, used(EVENING));
        List<String> cover = cover();
        has(cover, YOUTUBE + " is blocked");
        has(cover, "This time's allowance (3 min) is used up. Free again at 22:15.");
        has(cover, "Schedule: Evening");
        assertEquals("Running: Evening until 22:15", notice());
        pass(SEC);
        assertTrue("and it goes to the home screen", wentHome());
        assertTrue(app.getSharedPreferences("curfew", 0).getString("usage", "").contains(":" + 3 * MIN));

        // On the home screen the cover goes away; back in Instagram it is there again.
        front(HOME);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), INSTAGRAM + " is blocked");
        front(HOME);

        // 22:15: free.
        time(0, 22, 15);
        pass(SEC);
        assertEquals("No block running", notice());
        front(INSTAGRAM);
        pass(20 * SEC);
        assertTrue(cover().isEmpty());
        assertEquals(3 * MIN, used(EVENING));
        c.destroy();
    }

    @Test
    public void strictModeLocksSettingsOnlyOnceTheAllowanceIsUsedUp() {
        keep(evening(2));
        st.strict = true;
        st.saveStrict();
        time(0, 19, 0);
        watcher();
        front(SETTINGS);
        pass(10 * SEC);
        assertTrue("minutes are left: Settings opens", cover().isEmpty());
        assertEquals("Settings is not one of the schedule's apps", 0, used(EVENING));

        front(INSTAGRAM);
        pass(2 * MIN + 2 * SEC);
        has(cover(), INSTAGRAM + " is blocked");
        front(HOME);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());

        front(SETTINGS);
        pass(SEC);
        List<String> cover = cover();
        has(cover, SETTINGS + " is locked");
        has(cover, "Strict mode is on. Settings and the app installer stay locked until 22:15.");
    }

    @Test
    public void anOrdinaryBlockCoversAsBefore() {
        Schedule block = evening(0);
        keep(block);
        time(0, 19, 30);
        watcher();
        assertEquals("Running: Evening until 22:15", notice());
        front(INSTAGRAM);
        pass(SEC);
        List<String> cover = cover();
        has(cover, INSTAGRAM + " is blocked");
        has(cover, "Free again at 22:15.");
        pass(SEC);
        assertTrue(wentHome());
        front(WHATSAPP);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
        assertTrue("an ordinary block counts nothing", st.usage.isEmpty());
    }

    @Test
    public void twoAllowancesAndABlockShareTheNotification() {
        Schedule video = new Schedule();
        video.id = "own-video";
        video.name = "Video";
        video.windows.add(new Window(ScheduleMath.ALL_DAYS, 18 * 60, 23 * 60));
        video.apps.add(YOUTUBE);
        video.limitMinutes = 30;
        Schedule block = new Schedule();
        block.id = "own-block";
        block.name = "Dinner";
        block.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60, 19 * 60 + 10));
        block.apps.add(YOUTUBE);
        keep(evening(20), video, block);
        time(0, 19, 5);
        watcher();
        assertEquals("Running: Dinner until 19:10 · Evening: 20 min left · Video: 30 min left", notice());
        // YouTube is blocked by Dinner: while it is, its time counts in no allowance.
        front(YOUTUBE);
        pass(SEC);
        has(cover(), YOUTUBE + " is blocked");
        has(cover(), "Free again at 19:10.");
        pass(2 * MIN);
        assertEquals(0, used(EVENING));
        assertEquals(0, used("own-video"));
        // Instagram is Evening's only.
        front(INSTAGRAM);
        pass(MIN + 2 * SEC);
        assertTrue(cover().isEmpty());
        assertEquals(0, used("own-video"));
        assertEquals("Running: Dinner until 19:10 · Evening: 19 min left · Video: 30 min left", notice());
        // 19:10: Dinner is over, and YouTube counts in both.
        front(HOME);
        time(0, 19, 10);
        front(YOUTUBE);
        pass(5 * MIN + 2 * SEC);
        assertTrue(cover().isEmpty());
        assertEquals("Evening: 14 min left · Video: 25 min left", notice());
    }
}
