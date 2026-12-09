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
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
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
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;
import java.util.TreeSet;

/**
 * The real screens and the real watcher on a simulated phone (Robolectric: Android's own code, running on the JVM).
 * The other tests check the rules; this checks what they can't: that the screens build and say the right thing, that
 * they save, and that the watcher asks, covers and uncovers apps at the right moments.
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
    private static final String GAME = "com.example.candy";
    private static final String BANK = "com.example.bank";

    /** What the phone's date and time are ahead of its clock since boot: a test sets it to "change the date". */
    private static long wallShift;

    /**
     * Under Robolectric the phone has one clock: the wall clock and the clock since boot are the same number, until a
     * test changes the date (wallShift).
     */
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
            return Instant.ofEpochMilli(SystemClock.uptimeMillis() + wallShift);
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
        wallShift = 0;
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 7);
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
        wallShift = 0;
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
        Shadows.shadowOf(usm).addEvent(pkg, SystemClock.uptimeMillis() + wallShift, UsageEvents.Event.MOVE_TO_FOREGROUND);
    }

    /** The phone's date and time are set this far ahead of where they were, and Android says so. */
    private void setTheDateAhead(long ms) {
        wallShift = ms;
        app.sendBroadcast(new Intent(Intent.ACTION_TIME_CHANGED));
        idle();
    }

    private Schedule evening() {
        Schedule s = new Schedule();
        s.id = EVENING;
        s.name = "Evening";
        s.windows.add(new Window(ScheduleMath.ALL_DAYS, 19 * 60, 22 * 60 + 15));
        s.apps.add(INSTAGRAM);
        s.apps.add(YOUTUBE);
        return s;
    }

    /** An app with an icon on the home screen, as Android would report it. */
    private void install(String pkg, String label, int category) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = pkg;
        ai.nonLocalizedLabel = label;
        ai.category = category;
        ai.flags = ApplicationInfo.FLAG_INSTALLED;
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkg;
        pi.applicationInfo = ai;
        Shadows.shadowOf(app.getPackageManager()).installPackage(pi);
        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.packageName = pkg;
        ri.activityInfo.name = pkg + ".Main";
        ri.activityInfo.applicationInfo = ai;
        Shadows.shadowOf(app.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ri);
    }

    /** The phone of these tests: two social or video apps, a game, a messenger, a bank and Settings. */
    private void installTheUsualApps() {
        install(INSTAGRAM, "Instagram", ApplicationInfo.CATEGORY_SOCIAL);
        install(YOUTUBE, "YouTube", ApplicationInfo.CATEGORY_VIDEO);
        install(GAME, "Candy Game", ApplicationInfo.CATEGORY_GAME);
        install(WHATSAPP, "WhatsApp", ApplicationInfo.CATEGORY_SOCIAL);
        install(BANK, "Bank", ApplicationInfo.CATEGORY_PRODUCTIVITY);
        install(SETTINGS, "Settings", ApplicationInfo.CATEGORY_UNDEFINED);
        // Curfew has an icon on the home screen too. Here it even calls itself a game.
        ApplicationInfo own = new ApplicationInfo();
        own.packageName = app.getPackageName();
        own.nonLocalizedLabel = "Curfew";
        own.category = ApplicationInfo.CATEGORY_GAME;
        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.packageName = own.packageName;
        ri.activityInfo.name = MainActivity.class.getName();
        ri.activityInfo.applicationInfo = own;
        Shadows.shadowOf(app.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ri);
    }

    /** The timed apps switched on now, as the screen would save them: up to 30 minutes, then 2 hours. */
    private void timedOn(String... apps) {
        Timed.change(st.timed, true, 30, 120, new TreeSet<>(Arrays.asList(apps)), Engine.stamp(app));
        st.saveTimed();
    }

    private void keep(Schedule... schedules) {
        for (Schedule s : schedules) {
            st.schedules.add(s);
        }
        st.saveSchedules();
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

    /** The fields that take a number, top to bottom. */
    private static List<EditText> numberFields(Activity a) {
        List<EditText> out = new ArrayList<>();
        for (EditText e : all(root(a), EditText.class)) {
            if ((e.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER) {
                out.add(e);
            }
        }
        return out;
    }

    private static EditText nameField(Activity a) {
        for (EditText e : all(root(a), EditText.class)) {
            if ((e.getInputType() & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_NUMBER) {
                return e;
            }
        }
        throw new AssertionError("no text field in " + screen(a));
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

    private ActivityController<MainActivity> mainScreen() {
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        return c;
    }

    /** The card of the timed apps on the main screen: the box under "Timed apps" that opens their screen. */
    private static View timedCard(Activity a) {
        List<TextView> all = all(root(a), TextView.class);
        for (int i = 0; i < all.size() - 1; i++) {
            if ("Timed apps".contentEquals(all.get(i).getText()) && all.get(i + 1).getParent() instanceof View) {
                View box = (View) all.get(i + 1).getParent();
                if (box.hasOnClickListeners()) {
                    return box;
                }
            }
        }
        throw new AssertionError("no timed apps card in " + screen(a));
    }

    @Test
    public void theMainScreenFollowsASessionOfTheTimedApps() {
        installTheUsualApps();
        time(0, 12, 0);
        ActivityController<MainActivity> c = mainScreen();
        List<String> t = screen(c.get());
        has(t, "Timed apps");
        has(t, "Off");
        hasPart(t, "each time you open one, it asks how long");
        lacksPart(t, "Running now");
        forgetStarted();
        timedCard(c.get()).performClick();
        assertEquals(TimedActivity.class.getName(), nextScreen().getComponent().getClassName());

        timedOn(INSTAGRAM, YOUTUBE);
        t = redrawn(c);
        has(t, "On");
        has(t, "2 apps: up to 30 min each time, then blocked for 2 h");
        has(t, "Free: the next one you open asks how long.");
        lacksPart(t, "Running now");

        time(0, 12, 30);
        assertTrue(Engine.startSession(app, 20));
        assertFalse("a second answer while one runs changes nothing", Engine.startSession(app, 30));
        t = redrawn(c);
        has(t, "Running now");
        has(t, "Timed apps: 20 min left, until 12:50");
        has(t, "In use until 12:50 (20 min left), then blocked until 14:50");
        time(0, 12, 45);
        t = redrawn(c);
        has(t, "Timed apps: 5 min left, until 12:50");
        has(t, "In use until 12:50 (5 min left), then blocked until 14:50");

        time(0, 12, 50);
        t = redrawn(c);
        has(t, "Timed apps blocked until 14:50");
        has(t, "Blocked until 14:50");
        lacksPart(t, "In use");
        assertFalse("no answer is taken during the block", Engine.startSession(app, 5));
        time(0, 14, 49);
        has(redrawn(c), "Blocked until 14:50");

        time(0, 14, 50);
        t = redrawn(c);
        lacksPart(t, "Running now");
        has(t, "Free: the next one you open asks how long.");
        assertNull("the session is forgotten", st.session);
        assertFalse(app.getSharedPreferences("curfew", 0).contains("session"));
    }

    @Test
    public void strictModeHoldsItsSwitchFromTheAnswerAndSettingsDuringTheBlock() {
        installTheUsualApps();
        st.strict = true;
        st.saveStrict();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        ActivityController<MainActivity> c = mainScreen();
        List<String> t = screen(c.get());
        hasPart(t, "With timed apps, this switch locks from the moment a session starts");
        lacksPart(t, "On, locked");
        watcher();
        // Nothing runs: Settings opens.
        front(SETTINGS);
        pass(2 * SEC);
        assertTrue("nothing covers Settings: " + cover(), cover().isEmpty());

        time(0, 12, 30);
        assertTrue(Engine.startSession(app, 10));
        t = redrawn(c);
        has(t, "On, locked");
        has(t, "Locked until 14:40: a session of the timed apps is running, so this switch can't be changed until the "
                + "block after it ends. Settings and the app installer stay open until the session is over.");
        // The switch does not go off.
        all(root(c.get()), Switch.class).get(0).performClick();
        idle();
        assertTrue(st.strict);
        assertEquals("Strict mode stays on until 14:40.", ShadowToast.getTextOfLatestToast());
        // During the session Settings still opens.
        front(SETTINGS);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());

        // 12:40: the block. Settings is covered, and Curfew leaves it at once.
        time(0, 12, 40);
        forgetStarted();
        pass(SEC);
        List<String> cover = cover();
        has(cover, "Settings is locked");
        has(cover, "Strict mode is on. Settings and the app installer stay locked until 14:40.");
        has(cover, "Timed apps");
        assertTrue(wentHome());
        t = redrawn(c);
        has(t, "Locked until 14:40. Running schedules, this switch, Settings and the app installer unlock when the block ends.");
        has(t, "Blocked until 14:40 (locked)");

        // 14:40: everything opens again.
        front(HOME);
        time(0, 14, 40);
        front(SETTINGS);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
        t = redrawn(c);
        lacksPart(t, "On, locked");
        all(root(c.get()), Switch.class).get(0).performClick();
        idle();
        assertFalse(st.strict);
    }

    @Test
    public void withoutStrictModeSettingsStaysOpenDuringTheBlock() {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        watcher();
        assertTrue(Engine.startSession(app, 5));
        time(0, 12, 10);
        front(SETTINGS);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "Instagram is blocked");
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

    // ---- the timed apps' screen ----

    private ActivityController<TimedActivity> timedScreen() {
        ActivityController<TimedActivity> c = Robolectric.buildActivity(TimedActivity.class).setup();
        idle();
        return c;
    }

    private static Switch theSwitch(Activity a) {
        return all(root(a), Switch.class).get(0);
    }

    @Test
    public void theTimedAppsScreenStartsFromTheGamesSocialAndVideoAppsOnThePhone() throws Exception {
        installTheUsualApps();
        time(0, 12, 0);
        ActivityController<TimedActivity> c = timedScreen();
        List<String> t = screen(c.get());
        has(t, "Timed apps");
        has(t, "Off");
        assertFalse(theSwitch(c.get()).isChecked());
        assertEquals("30", numberFields(c.get()).get(0).getText().toString());
        assertEquals("120", numberFields(c.get()).get(1).getText().toString());
        has(t, "The question will offer: 5 min, 10 min, 15 min, 20 min, 30 min.");
        has(t, "That is 2 h.");
        has(t, "Apps that ask (3)");
        has(t, "Curfew ticked the games, social and video apps it recognised. Check the list before you save: "
                + "Candy Game, Instagram, YouTube");
        assertTrue("nothing is stored by looking", st.timed.apps.isEmpty());

        // Saved while still off: the list is kept, nothing is asked, nothing is watched.
        button(c.get(), "Save").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(st.timed.on);
        assertEquals(new TreeSet<>(Arrays.asList(GAME, INSTAGRAM, YOUTUBE)), st.timed.apps.keySet());
        ActivityController<MainActivity> main = mainScreen();
        has(screen(main.get()), "3 apps on the list. Tap to check it and turn it on.");

        // Opened again: it is the saved list now, not a proposal.
        c = timedScreen();
        lacksPart(screen(c.get()), "Curfew ticked");
        has(screen(c.get()), "Candy Game, Instagram, YouTube");
        // Switching on asks first.
        theSwitch(c.get()).performClick();
        has(screen(c.get()), "On");
        button(c.get(), "Save").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertEquals("Save these rules?", Shadows.shadowOf(d).getTitle().toString());
        assertEquals("3 apps: up to 30 min each time, then blocked for 2 h.\n\nFrom now on an easier rule (an app off "
                + "the list, more minutes, a shorter block, switching this off) only starts to count 24 hours after "
                + "you save it.", Shadows.shadowOf(d).getMessage().toString());
        assertFalse("nothing is saved before the answer", st.timed.on);
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        assertFalse(st.timed.on);
        assertFalse(c.get().isFinishing());
        button(c.get(), "Save").performClick();
        idle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertTrue(st.timed.on);
        assertTrue(st.timed.watching());
        assertTrue(app.getSharedPreferences("curfew", 0).getString("timed", "").contains("\"on\":true"));
        List<String> m = redrawn(main);
        has(m, "On");
        has(m, "3 apps: up to 30 min each time, then blocked for 2 h");
        has(m, "Free: the next one you open asks how long.");
        // It is read back from what was stored.
        field(Store.class, "instance").set(null, null);
        Store again = Store.get(app);
        assertTrue(again.timed.on);
        assertEquals(30, again.timed.limit);
        assertEquals(120, again.timed.block);
        assertEquals(new TreeSet<>(Arrays.asList(GAME, INSTAGRAM, YOUTUBE)), again.timed.apps.keySet());
        assertNotNull(again.timed.apps.get(GAME).added);
        assertNotNull(again.timed.onSince);
    }

    @Test
    public void easierRulesWaitADayOnTheScreens() throws Exception {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM, YOUTUBE);
        time(0, 13, 0);
        ActivityController<TimedActivity> c = timedScreen();
        assertTrue(theSwitch(c.get()).isChecked());
        numberFields(c.get()).get(0).setText("45");
        numberFields(c.get()).get(1).setText("60");
        has(screen(c.get()), "The question will offer: 5 min, 10 min, 15 min, 20 min, 30 min, 45 min.");
        has(screen(c.get()), "That is 1 h.");
        theSwitch(c.get()).performClick();
        button(c.get(), "Save").performClick();
        idle();
        assertNull("easier rules wait anyway: no question", ShadowAlertDialog.getLatestAlertDialog());
        assertTrue(c.get().isFinishing());
        assertEquals("Saved. Switches off on Wednesday 13:00. Up to 45 min from Wednesday 13:00. "
                + "Blocked for 1 h from Wednesday 13:00.", ShadowToast.getTextOfLatestToast());
        assertTrue(st.timed.on);
        assertEquals(30, st.timed.limit);
        assertEquals(120, st.timed.block);

        ActivityController<MainActivity> main = mainScreen();
        List<String> m = screen(main.get());
        has(m, "On");
        has(m, "2 apps: up to 30 min each time, then blocked for 2 h");
        has(m, "Switches off on Wednesday 13:00.");
        has(m, "Up to 45 min from Wednesday 13:00.");
        has(m, "Blocked for 1 h from Wednesday 13:00.");

        // The screen shows what was asked for, and says what is still in force.
        time(0, 20, 0);
        c = timedScreen();
        List<String> t = screen(c.get());
        assertFalse(theSwitch(c.get()).isChecked());
        assertEquals("45", numberFields(c.get()).get(0).getText().toString());
        assertEquals("60", numberFields(c.get()).get(1).getText().toString());
        has(t, "Switching off was asked for: it is on until Wednesday 13:00. Turn the switch on and save to keep it on.");
        has(t, "Now 30 min. 45 min counts from Wednesday 13:00.");
        has(t, "Now 2 h. 1 h counts from Wednesday 13:00.");
        // Keeping it on after all is the stricter thing: it asks, and then the switch no longer waits.
        theSwitch(c.get()).performClick();
        button(c.get(), "Save").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Save these rules?", Shadows.shadowOf(d).getTitle().toString());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertNull(st.timed.offAsked);
        assertEquals("the other two keep the day they started", 45, st.timed.limitNext);
        m = redrawn(main);
        lacksPart(m, "Switches off");
        has(m, "Up to 45 min from Wednesday 13:00.");

        // A session still gets the rules in force.
        assertTrue(Engine.startSession(app, 45));
        assertEquals(30, st.session.minutes);
        assertEquals(120, st.session.block);

        // Wednesday 12:59: not yet. A day after they were saved (a moment past 13:00): they count.
        time(1, 12, 59);
        m = redrawn(main);
        has(m, "2 apps: up to 30 min each time, then blocked for 2 h");
        has(m, "Up to 45 min from 13:00.");
        time(1, 13, 1);
        m = redrawn(main);
        has(m, "2 apps: up to 45 min each time, then blocked for 1 h");
        lacksPart(m, "from 13:00");
        assertEquals(45, st.timed.limit);
        assertEquals(60, st.timed.block);
        assertTrue(st.timed.on);
        String stored = app.getSharedPreferences("curfew", 0).getString("timed", "");
        assertTrue(stored, stored.contains("\"limit\":45") && stored.contains("\"limitNext\":0"));
    }

    @Test
    public void theTimedAppsScreenChecksWhatIsTyped() {
        installTheUsualApps();
        time(0, 12, 0);
        ActivityController<TimedActivity> c = timedScreen();
        EditText limit = numberFields(c.get()).get(0);
        EditText block = numberFields(c.get()).get(1);
        limit.setText("999");
        has(screen(c.get()), "The question will offer: 5 min, 10 min, 15 min, 20 min, 30 min, 45 min, 1 h, 1 h 30 min, 2 h, 3 h. "
                + "3 h is the most.");
        limit.setText("7");
        has(screen(c.get()), "The question will offer: 5 min, 7 min.");
        block.setText("2");
        has(screen(c.get()), "That is 5 min. 5 minutes is the least.");
        block.setText("5000");
        has(screen(c.get()), "That is 24 h. 24 hours is the most.");
        limit.setText("");
        has(screen(c.get()), "Type a number from 1 to 180.");
        button(c.get(), "Save").performClick();
        idle();
        assertEquals("Type the most minutes for one time.", ShadowToast.getTextOfLatestToast());
        assertFalse(c.get().isFinishing());
        limit.setText("20");
        block.setText("");
        has(screen(c.get()), "Type a number from 5 to 1440.");
        button(c.get(), "Save").performClick();
        idle();
        assertEquals("Type how many minutes the apps are blocked afterwards.", ShadowToast.getTextOfLatestToast());
        assertFalse(c.get().isFinishing());

        // What was typed survives the screen being rebuilt (the phone turned on its side).
        block.setText("90");
        theSwitch(c.get()).performClick();
        c.recreate();
        idle();
        assertEquals("20", numberFields(c.get()).get(0).getText().toString());
        assertEquals("90", numberFields(c.get()).get(1).getText().toString());
        assertTrue(theSwitch(c.get()).isChecked());
        has(screen(c.get()), "Apps that ask (3)");
        hasPart(screen(c.get()), "Curfew ticked");
        assertFalse("not saved yet", st.timed.on);
    }

    /** The app picker's dialog, once it has listed the phone's apps. */
    private ListView pickerList() throws Exception {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("the app picker is open", d);
        ListView list = all(d.getWindow().getDecorView(), ListView.class).get(0);
        for (int i = 0; i < 200 && list.getAdapter().getCount() == 0; i++) {
            Thread.sleep(10);
            idle();
        }
        assertTrue("the picker lists the phone's apps", list.getAdapter().getCount() > 0);
        return list;
    }

    private static List<String> pickerLabels(ListView list) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < list.getAdapter().getCount(); i++) {
            out.add(texts(list.getAdapter().getView(i, null, list)).get(0));
        }
        return out;
    }

    private void tick(ListView list, String label) {
        int i = pickerLabels(list).indexOf(label);
        assertTrue("the picker has " + label + ": " + pickerLabels(list), i >= 0);
        list.performItemClick(null, i, i);
    }

    @Test
    public void appsAreTickedInThePickerAndLeaveTheListADayLater() throws Exception {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM, YOUTUBE);
        time(0, 13, 0);
        ActivityController<TimedActivity> c = timedScreen();
        has(screen(c.get()), "Apps that ask (2)");
        has(screen(c.get()), "Instagram, YouTube");
        button(c.get(), "Apps that ask (2)").performClick();
        idle();
        ListView list = pickerList();
        assertEquals("the ticked ones first, then by name; Curfew itself is not offered",
                Arrays.asList("Instagram", "YouTube", "Bank", "Candy Game", "Settings", "WhatsApp"), pickerLabels(list));
        tick(list, "YouTube");
        tick(list, "Candy Game");
        tick(list, "Bank");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        has(screen(c.get()), "Apps that ask (3)");
        has(screen(c.get()), "Bank, Candy Game, Instagram");
        button(c.get(), "Save").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals("Saved. 1 app leaves the list by Wednesday 13:00.", ShadowToast.getTextOfLatestToast());
        assertEquals("YouTube is still on the list", new TreeSet<>(Arrays.asList(BANK, GAME, INSTAGRAM, YOUTUBE)),
                st.timed.apps.keySet());
        assertTrue(Engine.timedApp(app, YOUTUBE));
        assertTrue(Engine.timedApp(app, BANK));
        assertFalse(Engine.timedApp(app, WHATSAPP));
        assertFalse("Curfew is never timed", Engine.timedApp(app, app.getPackageName()));

        // Five minutes later: the bank was a slip. It comes off at once; the game stays.
        time(0, 13, 5);
        c = timedScreen();
        List<String> t = screen(c.get());
        has(t, "Apps that ask (3)");
        has(t, "YouTube leaves the list on Wednesday 13:00. Tick it again to keep it.");
        button(c.get(), "Apps that ask (3)").performClick();
        idle();
        tick(pickerList(), "Bank");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        button(c.get(), "Save").performClick();
        idle();
        assertEquals(new TreeSet<>(Arrays.asList(GAME, INSTAGRAM, YOUTUBE)), st.timed.apps.keySet());
        assertFalse(Engine.timedApp(app, BANK));

        // An hour later the game is unticked too: no longer new, so it waits its own day.
        time(0, 14, 5);
        c = timedScreen();
        button(c.get(), "Apps that ask (2)").performClick();
        idle();
        tick(pickerList(), "Candy Game");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        button(c.get(), "Save").performClick();
        idle();
        assertEquals("Saved. 2 apps leave the list by Wednesday 14:05.", ShadowToast.getTextOfLatestToast());
        ActivityController<MainActivity> main = mainScreen();
        has(screen(main.get()), "3 apps: up to 30 min each time, then blocked for 2 h");
        has(screen(main.get()), "2 apps leave the list by Wednesday 14:05.");

        // Wednesday, a day after each was saved: YouTube is gone, then the game too.
        time(1, 12, 59);
        assertTrue(Engine.timedApp(app, YOUTUBE));
        time(1, 13, 1);
        List<String> m = redrawn(main);
        has(m, "2 apps: up to 30 min each time, then blocked for 2 h");
        has(m, "1 app leaves the list by 14:05.");
        assertFalse(Engine.timedApp(app, YOUTUBE));
        assertTrue(Engine.timedApp(app, GAME));
        time(1, 14, 6);
        m = redrawn(main);
        has(m, "1 app: up to 30 min each time, then blocked for 2 h");
        lacksPart(m, "the list by");
        assertEquals(new TreeSet<>(Arrays.asList(INSTAGRAM)), st.timed.apps.keySet());
    }

    @Test
    public void switchingOnNeedsAnApp() {
        time(0, 12, 0);
        // A phone on which Curfew recognises nothing.
        ActivityController<TimedActivity> c = timedScreen();
        has(screen(c.get()), "Apps that ask (0)");
        has(screen(c.get()), "No apps chosen yet.");
        theSwitch(c.get()).performClick();
        button(c.get(), "Save").performClick();
        idle();
        assertEquals("Choose at least one app.", ShadowToast.getTextOfLatestToast());
        assertFalse(c.get().isFinishing());
        assertFalse(st.timed.on);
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
    public void whatWasTypedSurvivesTheScreenBeingRebuilt() {
        keep(evening());
        ActivityController<ScheduleActivity> c = edit(EVENING);
        List<String> t = screen(c.get());
        has(t, "Edit schedule");
        lacksPart(t, "Allowance");
        assertTrue("a schedule has no number to type any more", numberFields(c.get()).isEmpty());
        nameField(c.get()).setText("Late evening");
        c.recreate();
        idle();
        assertEquals("Late evening", nameField(c.get()).getText().toString());
        assertEquals("not saved yet", "Evening", st.find(EVENING).name);
        button(c.get(), "Save").performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals("Late evening", st.find(EVENING).name);
        assertFalse(app.getSharedPreferences("curfew", 0).getString("schedules", "").contains("\"limit\""));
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
        button(c.get(), "Create schedule").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertEquals("This starts now", Shadows.shadowOf(d).getTitle().toString());
        assertEquals("Strict mode is on, so this schedule will be locked until 12:00. "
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
        Schedule all = evening();
        all.windows.clear();
        all.windows.add(new Window(ScheduleMath.ALL_DAYS, 6 * 60, 6 * 60));
        all.enabled = false;
        keep(all);
        ActivityController<ScheduleActivity> c = edit(EVENING);
        nameField(c.get()).setText("Always");
        button(c.get(), "Save").performClick();
        idle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertEquals("These times cover the whole week", Shadows.shadowOf(d).getTitle().toString());
        assertEquals("not saved yet", "Evening", st.find(EVENING).name);
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        idle();
        assertFalse(c.get().isFinishing());
        assertEquals("Evening", st.find(EVENING).name);
        button(c.get(), "Save").performClick();
        idle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(c.get().isFinishing());
        assertEquals("Always", st.find(EVENING).name);
    }

    @Test
    public void aScheduleChoosesItsAppsInTheSamePicker() throws Exception {
        installTheUsualApps();
        keep(evening());
        ActivityController<ScheduleActivity> c = edit(EVENING);
        has(screen(c.get()), "Apps to block (2)");
        has(screen(c.get()), "Instagram, YouTube");
        button(c.get(), "Apps to block (2)").performClick();
        idle();
        ListView list = pickerList();
        tick(list, "Candy Game");
        tick(list, "Instagram");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
        has(screen(c.get()), "Apps to block (2)");
        has(screen(c.get()), "Candy Game, YouTube");
        button(c.get(), "Save").performClick();
        idle();
        assertEquals(new TreeSet<>(Arrays.asList(GAME, YOUTUBE)), new TreeSet<>(st.find(EVENING).apps));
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

    /** What Curfew has put over the other apps now (not the screens of Curfew itself that a test has open). */
    private List<View> overlays() {
        ShadowWindowManagerImpl wm = Shadow.extract(app.getSystemService(Context.WINDOW_SERVICE));
        List<View> out = new ArrayList<>();
        for (View v : wm.getViews()) {
            if (v.getLayoutParams() instanceof WindowManager.LayoutParams
                    && ((WindowManager.LayoutParams) v.getLayoutParams()).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
                out.add(v);
            }
        }
        return out;
    }

    /** What covers the screen now: the lines of the cover, or nothing. */
    private List<String> cover() {
        List<String> out = new ArrayList<>();
        for (View v : overlays()) {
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

    private Button coverButton(String text) {
        for (View v : overlays()) {
            for (Button b : all(v, Button.class)) {
                if (text.contentEquals(b.getText())) {
                    return b;
                }
            }
        }
        throw new AssertionError("no button [" + text + "] on " + cover());
    }

    private void lock(boolean locked) {
        KeyguardManager km = (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
        Shadows.shadowOf(km).setKeyguardLocked(locked);
    }

    @Test
    public void aTimedAppAsksHowLongAndTheAnswerRunsOnTheClockThenBlocks() {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM, YOUTUBE);
        watcher();
        assertEquals("No block running. Timed apps ask before they open.", notice());
        // Other apps open as ever.
        front(WHATSAPP);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());

        time(0, 12, 30);
        forgetStarted();
        front(INSTAGRAM);
        pass(SEC);
        assertEquals(Arrays.asList("How long on Instagram?",
                "The time runs on the clock for all your timed apps, in the app or not. When it is over they are "
                        + "blocked for 2 h.",
                "5 min", "10 min", "15 min", "20 min", "30 min", "Not now"), cover());
        pass(5 * SEC);
        assertFalse("the app stays where it is under the question", wentHome());
        assertNull(st.session);

        coverButton("20 min").performClick();
        idle();
        assertTrue("the answer uncovers the app", cover().isEmpty());
        assertNotNull(st.session);
        assertEquals(20, st.session.minutes);
        assertEquals(120, st.session.block);
        assertTrue(app.getSharedPreferences("curfew", 0).getString("session", "").contains("\"minutes\":20"));
        long start = SystemClock.uptimeMillis();
        pass(SEC);
        assertEquals("Timed apps: 20 min left, then blocked until 14:50", notice());

        // The same answer covers the other timed app.
        front(YOUTUBE);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());
        // Fifteen minutes on the home screen and in another app: the clock keeps running.
        front(HOME);
        pass(10 * MIN);
        front(WHATSAPP);
        pass(5 * MIN);
        assertTrue(cover().isEmpty());
        assertEquals("Timed apps: 5 min left, then blocked until 14:50", notice());

        // Back in Instagram. With a minute left a strip says so, for six seconds.
        front(INSTAGRAM);
        pass(start + 19 * MIN - 2 * SEC - SystemClock.uptimeMillis());
        assertTrue(cover().isEmpty());
        pass(3 * SEC);
        assertEquals(Arrays.asList("1 minute left. Then your timed apps are blocked until 14:50."), cover());
        pass(7 * SEC);
        assertTrue("the strip goes by itself", cover().isEmpty());
        pass(20 * SEC);
        assertTrue("and is shown once", cover().isEmpty());
        assertFalse(wentHome());

        // 20 minutes after the answer: blocked, and Curfew goes to the home screen.
        pass(start + 20 * MIN + SEC - SystemClock.uptimeMillis());
        assertEquals(Arrays.asList("Instagram is blocked",
                "Your 20 min are over. Timed apps are free again at 14:50.", "Timed apps", "Go to the home screen"), cover());
        pass(SEC);
        assertTrue(wentHome());
        assertEquals("Timed apps blocked until 14:50", notice());
        front(HOME);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
        front(YOUTUBE);
        pass(SEC);
        has(cover(), "YouTube is blocked");
        // An app that is not on the list is not touched, and neither is Settings (strict mode is off).
        front(WHATSAPP);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
        front(GAME);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());

        // Just before the two hours are over: still blocked. After: the next one asks again.
        front(HOME);
        pass(start + 140 * MIN - 5 * SEC - SystemClock.uptimeMillis());
        front(YOUTUBE);
        pass(SEC);
        has(cover(), "YouTube is blocked");
        front(HOME);
        pass(start + 140 * MIN + SEC - SystemClock.uptimeMillis());
        assertEquals("No block running. Timed apps ask before they open.", notice());
        forgetStarted();
        front(YOUTUBE);
        pass(SEC);
        has(cover(), "How long on YouTube?");
        assertNull(st.session);
        assertFalse(wentHome());
    }

    @Test
    public void noAnswerGoesToTheHomeScreen() {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        watcher();
        forgetStarted();
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "How long on Instagram?");
        pass(WatchService.ASK_TIMEOUT_MS - 3 * SEC);
        assertFalse("for 20 seconds the question waits", wentHome());
        pass(4 * SEC);
        assertTrue("then Curfew leaves the app", wentHome());
        assertNull(st.session);
        front(HOME);
        pass(SEC);
        assertTrue(cover().isEmpty());

        // "Not now" leaves at once, and nothing starts.
        front(INSTAGRAM);
        pass(SEC);
        coverButton("Not now").performClick();
        idle();
        assertTrue(wentHome());
        assertNull(st.session);
        // Until the phone says the app was left, the question stays: the app is not seen in between.
        pass(SEC);
        has(cover(), "How long on Instagram?");
        front(HOME);
        pass(SEC);
        assertTrue(cover().isEmpty());
        front(INSTAGRAM);
        pass(SEC);
        // The longest answer offered is the limit.
        coverButton("30 min").performClick();
        idle();
        assertEquals(30, st.session.minutes);
    }

    @Test
    public void changingTheDateDoesNotEndTheBlockAndARestartKeepsIt() throws Exception {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        // An easier rule is waiting too.
        Timed.change(st.timed, true, 60, 120, new TreeSet<>(Arrays.asList(INSTAGRAM)), Engine.stamp(app));
        ServiceController<WatchService> w = watcher();
        time(0, 12, 30);
        assertTrue(Engine.startSession(app, 5));
        time(0, 12, 36);
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "Instagram is blocked");
        hasPart(cover(), "free again at 14:35");

        // The date is set two days ahead: still blocked, for the same two hours, and the easier rule still waits.
        front(HOME);
        pass(4 * SEC);
        setTheDateAhead(2 * 24 * 60 * MIN);
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "Instagram is blocked");
        assertEquals(Timed.BLOCKED, Engine.look(app).timed.phase);
        assertEquals("two hours less the seven minutes that passed", 14 * 60 + 35,
                ZonedDateTime.ofInstant(Instant.ofEpochMilli(Engine.look(app).timed.blockedUntil), ZONE).getHour() * 60
                        + ZonedDateTime.ofInstant(Instant.ofEpochMilli(Engine.look(app).timed.blockedUntil), ZONE).getMinute());
        assertEquals(30, st.timed.limit);
        assertEquals(60, st.timed.limitNext);
        // Set back again: nothing moved.
        setTheDateAhead(0);
        pass(SEC);
        assertEquals(Timed.BLOCKED, Engine.look(app).timed.phase);
        assertEquals(at(0, 14, 35), Engine.look(app).timed.blockedUntil);

        // The phone is restarted at 13:00: Curfew starts again from what it stored, and the block is still there.
        front(HOME);
        time(0, 13, 0);
        w.destroy();
        field(Store.class, "instance").set(null, null);
        field(WatchService.class, "instance").set(null, null);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 8);
        st = Store.get(app);
        assertNotNull(st.session);
        watcher();
        assertEquals("Timed apps blocked until 14:35", notice());
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "Instagram is blocked");
        front(HOME);
        time(0, 14, 35);
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "How long on Instagram?");
    }

    @Test
    public void aScheduleThatBlocksComesBeforeTheQuestion() {
        installTheUsualApps();
        keep(evening());
        time(0, 12, 0);
        timedOn(INSTAGRAM, YOUTUBE);
        watcher();
        // 18:50: a session of 30 minutes. At 19:00 the Evening schedule starts and blocks the app all the same.
        time(0, 18, 50);
        assertTrue(Engine.startSession(app, 30));
        front(INSTAGRAM);
        pass(2 * SEC);
        assertTrue(cover().isEmpty());
        time(0, 19, 0);
        pass(SEC);
        assertEquals(Arrays.asList("Instagram is blocked", "Free again at 22:15.", "Schedule: Evening", "Go to the home screen"), cover());
        assertEquals("Running: Evening until 22:15 · Timed apps: 20 min left, then blocked until 21:20", notice());
        // 21:30: the session and its block are long over, the schedule still runs: no question, the schedule's cover.
        front(HOME);
        time(0, 21, 30);
        front(YOUTUBE);
        pass(SEC);
        has(cover(), "YouTube is blocked");
        has(cover(), "Free again at 22:15.");
        lacksPart(cover(), "How long");
        assertEquals("Running: Evening until 22:15", notice());
        // 22:15: the schedule is over, and the timed apps ask again.
        front(HOME);
        time(0, 22, 15);
        front(YOUTUBE);
        pass(SEC);
        has(cover(), "How long on YouTube?");
    }

    @Test
    public void nothingAsksOnTheLockScreenOrWithTheScreenOff() {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        watcher();
        lock(true);
        forgetStarted();
        front(INSTAGRAM);
        pass(WatchService.ASK_TIMEOUT_MS + 5 * SEC);
        assertTrue("locked: no question", cover().isEmpty());
        assertFalse("and nothing sends the phone home behind the lock screen", wentHome());
        lock(false);
        pass(SEC);
        has(cover(), "How long on Instagram?");
        // The screen goes off: the question is taken away, and comes back with the screen.
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        idle();
        assertTrue(cover().isEmpty());
        pass(WatchService.ASK_TIMEOUT_MS + 5 * SEC);
        assertTrue(cover().isEmpty());
        assertFalse(wentHome());
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        idle();
        pass(SEC);
        has(cover(), "How long on Instagram?");
    }

    @Test
    public void whileItIsOffOrTheListIsEmptyNothingAsks() {
        installTheUsualApps();
        time(0, 12, 0);
        Timed.change(st.timed, false, 30, 120, new TreeSet<>(Arrays.asList(INSTAGRAM)), Engine.stamp(app));
        st.saveTimed();
        watcher();
        assertEquals("No block running", notice());
        front(INSTAGRAM);
        pass(20 * SEC);
        assertTrue(cover().isEmpty());
        assertFalse(Engine.timedApp(app, INSTAGRAM));
        assertFalse(Engine.startSession(app, 10));
        assertNull(st.session);
    }

    @Test
    public void whatIsNeverBlockedIsNeverTimed() {
        installTheUsualApps();
        time(0, 12, 0);
        // Curfew's own name got on the list somehow.
        timedOn(INSTAGRAM, app.getPackageName());
        assertTrue(Engine.timedApp(app, INSTAGRAM));
        assertFalse("Curfew itself is never timed", Engine.timedApp(app, app.getPackageName()));
        assertFalse(Engine.timedApp(app, null));
        watcher();
        front(app.getPackageName());
        pass(2 * SEC);
        assertTrue(cover().isEmpty());
    }

    @Test
    public void whenTheListGoesOffItsBlockEndsWithIt() {
        installTheUsualApps();
        time(0, 12, 0);
        timedOn(INSTAGRAM);
        // 13:00: switching off is asked for. It counts on Wednesday at 13:00.
        time(0, 13, 0);
        Timed.change(st.timed, false, 30, 120, new TreeSet<>(Arrays.asList(INSTAGRAM)), Engine.stamp(app));
        st.saveTimed();
        watcher();
        // Wednesday 12:30: twenty minutes, so blocked from 12:50 to 14:50.
        time(1, 12, 30);
        assertTrue(Engine.startSession(app, 20));
        time(1, 12, 55);
        front(INSTAGRAM);
        pass(SEC);
        has(cover(), "Instagram is blocked");
        assertEquals("Timed apps blocked until 14:50", notice());
        // A moment past 13:00 the list is off, and nothing of it is left.
        front(HOME);
        time(1, 13, 1);
        front(INSTAGRAM);
        pass(20 * SEC);
        assertTrue(cover().isEmpty());
        assertFalse(st.timed.on);
        assertNull(st.session);
        assertEquals("No block running", notice());
        assertEquals(Timed.FREE, Engine.look(app).timed.phase);
        assertEquals(0, Engine.look(app).heldUntil());
    }

    @Test
    public void anOrdinaryBlockCoversAsBefore() {
        keep(evening());
        time(0, 19, 30);
        watcher();
        assertEquals("Running: Evening until 22:15", notice());
        front(INSTAGRAM);
        pass(SEC);
        List<String> cover = cover();
        has(cover, INSTAGRAM + " is blocked");
        has(cover, "Free again at 22:15.");
        has(cover, "Schedule: Evening");
        pass(SEC);
        assertTrue(wentHome());
        front(WHATSAPP);
        pass(4 * SEC);
        assertTrue(cover().isEmpty());
    }

    // ---- coming from version 1.9 ----

    @Test
    public void anOldAllowanceIsSwitchedOffAndItsAppsGoOnTheTimedList() throws Exception {
        String window = "\"windows\":[{\"days\":127,\"start\":1140,\"end\":1335}]";
        app.getSharedPreferences("curfew", 0).edit()
                .putString("schedules", "["
                        + "{\"id\":\"own-evening\",\"name\":\"Evening\"," + window + ",\"allowMode\":false,\"enabled\":true,"
                        + "\"limit\":20,\"apps\":[\"" + INSTAGRAM + "\",\"" + YOUTUBE + "\"]},"
                        + "{\"id\":\"own-phone\",\"name\":\"Phone\"," + window + ",\"allowMode\":true,\"enabled\":true,"
                        + "\"limit\":15,\"apps\":[\"" + WHATSAPP + "\"]},"
                        + "{\"id\":\"own-plain\",\"name\":\"Dinner\"," + window + ",\"allowMode\":false,\"enabled\":true,"
                        + "\"limit\":0,\"apps\":[\"" + GAME + "\"]}]")
                .putString("usage", "{\"own-evening\":{\"29500000\":60000}}")
                .commit();
        field(Store.class, "instance").set(null, null);
        st = Store.get(app);
        assertEquals("Evening (was an allowance)", st.find(EVENING).name);
        assertFalse("it does not start blocking for its whole time", st.find(EVENING).enabled);
        assertEquals("Phone (was an allowance)", st.find("own-phone").name);
        assertFalse(st.find("own-phone").enabled);
        assertEquals("a schedule without an allowance is left alone", "Dinner", st.find("own-plain").name);
        assertTrue(st.find("own-plain").enabled);
        assertEquals("the apps it listed are on the timed list; the \"whole phone except\" one has no list to move",
                new TreeSet<>(Arrays.asList(INSTAGRAM, YOUTUBE)), st.timed.apps.keySet());
        assertFalse("which stays off until it is turned on", st.timed.on);
        String stored = app.getSharedPreferences("curfew", 0).getString("schedules", "");
        assertFalse(stored, stored.contains("\"limit\""));
        assertFalse(app.getSharedPreferences("curfew", 0).contains("usage"));

        // 19:30, inside its old time: Instagram is free, the plain schedule blocks as ever.
        time(0, 19, 30);
        List<Engine.Active> active = Engine.look(app).active;
        assertEquals(1, active.size());
        assertEquals("own-plain", active.get(0).schedule.id);
        ActivityController<MainActivity> main = mainScreen();
        List<String> t = screen(main.get());
        has(t, "Evening (was an allowance)");
        has(t, "2 apps on the list. Tap to check it and turn it on.");

        // Curfew starts again: nothing is moved twice.
        field(Store.class, "instance").set(null, null);
        st = Store.get(app);
        assertEquals("Evening (was an allowance)", st.find(EVENING).name);
        assertEquals(2, st.timed.apps.size());
        // The proposal is not mixed into a list that already has apps.
        installTheUsualApps();
        ActivityController<TimedActivity> c = timedScreen();
        has(screen(c.get()), "Apps that ask (2)");
        lacksPart(screen(c.get()), "Curfew ticked");
    }
}
