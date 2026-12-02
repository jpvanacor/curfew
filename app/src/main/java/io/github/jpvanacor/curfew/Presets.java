package io.github.jpvanacor.curfew;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Ready-made schedules taken from the Orders of the Day routine (version 45, December 2026):
 * normal days, Wednesday at the office, the goal wake times (06:45 on weekdays, 07:30 on weekends).
 * The office morning is the user's pick, study or the gym, so no fixed time can stand for it: it is only blocked
 * when Curfew follows Orders, which says each day which of the two it is.
 * With Follow Orders on, these three run at the hours Orders sends for each day (OrdersLink), and the times here are
 * what they fall back on.
 */
final class Presets {
    /** The Orders of the Day app stays open in the whole-phone blocks: its checklists and alarm live there. */
    static final String ORDERS = "io.github.jpvanacor.orders";

    static final String STUDY = "preset-study";
    static final String SCREENS_OFF = "preset-screens-off";
    static final String WORK = "preset-work";

    private static final int MON = 0;
    private static final int TUE = 1;
    private static final int WED = 2;
    private static final int THU = 3;
    private static final int FRI = 4;
    private static final int SAT = 5;
    private static final int SUN = 6;

    /** Always picked for Work when installed. */
    private static final Set<String> DISTRACTING = new HashSet<>(Arrays.asList(
            "com.instagram.android",
            "com.instagram.barcelona",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.twitter.android",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.reddit.frontpage",
            "com.google.android.youtube",
            "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient",
            "com.disney.disneyplus",
            "com.wbd.stream",
            "com.hbo.hbonow",
            "com.globo.globotv",
            "com.kwai.video",
            "com.pinterest",
            "tv.twitch.android.app",
            "com.snapchat.android",
            "com.tumblr"
    ));

    /** Never picked for Work: messages can be about work. */
    private static final Set<String> MESSAGING = new HashSet<>(Arrays.asList(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.facebook.orca",
            ORDERS
    ));

    private Presets() {
    }

    static List<String> ids() {
        return Arrays.asList(STUDY, SCREENS_OFF, WORK);
    }

    static boolean isPreset(String id) {
        return STUDY.equals(id) || SCREENS_OFF.equals(id) || WORK.equals(id);
    }

    static String name(String id) {
        switch (id) {
            case STUDY:
                return "Study";
            case SCREENS_OFF:
                return "Screens off";
            default:
                return "Work";
        }
    }

    static String summary(String id) {
        switch (id) {
            case STUDY:
                return "Your study blocks (phone in the drawer). Blocks the whole phone except Orders.";
            case SCREENS_OFF:
                return "From wind-down to your alarm. Blocks the whole phone except Orders.";
            default:
                return "Your work hours. Blocks social, video and game apps found on this phone; "
                        + "WhatsApp, Telegram and SMS stay open.";
        }
    }

    /** The times of each ready-made schedule. No Android classes, so the unit tests can check them. */
    static List<Window> windows(String id) {
        List<Window> w = new ArrayList<>();
        switch (id) {
            case STUDY:
                // Nothing on Wednesday morning: at the office the block after breakfast is study or the gym, as the
                // user picks that day, and the phone has to be free for the workout.
                w.add(new Window(days(MON, TUE, THU, FRI), at(8, 45), at(10, 0)));
                w.add(new Window(days(MON, TUE, THU), at(20, 20), at(20, 50)));
                w.add(new Window(days(SAT, SUN), at(8, 10), at(10, 55)));
                w.add(new Window(days(SAT), at(16, 0), at(17, 30)));
                break;
            case SCREENS_OFF:
                w.add(new Window(days(SUN, MON, TUE, WED, THU), at(22, 15), at(6, 45)));
                w.add(new Window(days(FRI, SAT), at(23, 15), at(7, 30)));
                break;
            default:
                w.add(new Window(ScheduleMath.WEEKDAYS, at(10, 0), at(11, 50)));
                w.add(new Window(ScheduleMath.WEEKDAYS, at(13, 0), at(19, 0)));
                break;
        }
        return w;
    }

    /**
     * The times a ready-made schedule came with in earlier versions, oldest first. Empty if its times never changed.
     * Study had a Wednesday morning time twice: 08:45 - 09:00 when the office day had the gym first (Orders 27), then
     * 07:25 - 08:30 when it had no gym (Orders 44). Since Orders 45 that morning is the user's pick, so it has none.
     */
    static List<List<Window>> windowsBefore(String id) {
        List<List<Window>> all = new ArrayList<>();
        if (!STUDY.equals(id)) {
            return all;
        }
        int[][] wednesday = {{at(8, 45), at(9, 0)}, {at(7, 25), at(8, 30)}};
        for (int[] time : wednesday) {
            List<Window> w = new ArrayList<>();
            w.add(new Window(days(MON, TUE, THU, FRI), at(8, 45), at(10, 0)));
            w.add(new Window(days(WED), time[0], time[1]));
            w.add(new Window(days(MON, TUE, THU), at(20, 20), at(20, 50)));
            w.add(new Window(days(SAT, SUN), at(8, 10), at(10, 55)));
            w.add(new Window(days(SAT), at(16, 0), at(17, 30)));
            all.add(w);
        }
        return all;
    }

    /**
     * The routine's new times for a ready-made schedule that still has exactly the times it came with in an earlier
     * version, otherwise null: a schedule whose times were changed by hand is left alone.
     */
    static List<Window> refreshed(String id, List<Window> current) {
        if (current == null) {
            return null;
        }
        for (List<Window> before : windowsBefore(id)) {
            if (key(before).equals(key(current))) {
                return windows(id);
            }
        }
        return null;
    }

    /** The same times in any order give the same key. */
    private static String key(List<Window> windows) {
        Set<String> parts = new TreeSet<>();
        for (Window w : windows) {
            parts.add(w.days + ":" + w.start + ":" + w.end);
        }
        return windows.size() + "/" + parts;
    }

    static Schedule build(Context context, String id) {
        Schedule s = new Schedule();
        s.id = id;
        s.name = name(id);
        s.windows = windows(id);
        s.enabled = true;
        if (WORK.equals(id)) {
            s.allowMode = false;
            s.apps.addAll(distractingApps(context));
        } else {
            s.allowMode = true;
            s.apps.add(ORDERS);
        }
        return s;
    }

    /** Installed social, video and game apps, plus the usual time sinks, without messaging apps. */
    static Set<String> distractingApps(Context context) {
        PackageManager pm = context.getPackageManager();
        Set<String> out = new TreeSet<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            if (r.activityInfo == null || r.activityInfo.applicationInfo == null) {
                continue;
            }
            ApplicationInfo ai = r.activityInfo.applicationInfo;
            String pkg = ai.packageName;
            if (MESSAGING.contains(pkg) || pkg.equals(context.getPackageName()) || Engine.isEssential(context, pkg)) {
                continue;
            }
            @SuppressWarnings("deprecation")
            boolean game = ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            boolean videoOrSocial = ai.category == ApplicationInfo.CATEGORY_VIDEO || ai.category == ApplicationInfo.CATEGORY_SOCIAL;
            if (game || videoOrSocial || DISTRACTING.contains(pkg)) {
                out.add(pkg);
            }
        }
        return out;
    }

    private static int days(int... list) {
        int mask = 0;
        for (int d : list) {
            mask |= 1 << d;
        }
        return mask;
    }

    private static int at(int hour, int minute) {
        return hour * 60 + minute;
    }
}
