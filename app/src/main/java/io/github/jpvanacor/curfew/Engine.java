package io.github.jpvanacor.curfew;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decides what is blocked right now. */
public final class Engine {
    /** Longest a strict lock can last: a 24-hour schedule plus a margin. */
    private static final long MAX_LOCK_MS = 25L * 60 * 60 * 1000;
    private static final long ESSENTIALS_TTL_MS = 5L * 60 * 1000;

    /** Never blocked, so calls, alarms, typing and the home screen keep working. */
    private static final String[] ALWAYS_ALLOWED = {
            "android",
            "com.android.systemui",
            "com.android.intentresolver",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.incallui",
            "com.samsung.android.incallui",
            "com.android.emergency",
            "com.google.android.apps.safetyhub",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.google.android.gms",
            "com.android.documentsui",
            "com.google.android.documentsui",
    };

    /**
     * Strict mode locks these apps while a block runs: Settings, the app installer and the phone makers'
     * app managers, where Curfew could be stopped, lose its permissions or be uninstalled.
     */
    public static final Set<String> GUARDED = new HashSet<>(Arrays.asList(
            "com.android.settings",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.miui.securitycenter",
            "com.samsung.android.lool",
            "com.samsung.android.sm",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.huawei.systemmanager"
    ));

    /** Answer the home intent but are not launchers (Settings has a fallback home screen). */
    private static final Set<String> NOT_LAUNCHERS = new HashSet<>(Arrays.asList(
            "com.android.settings",
            "com.google.android.setupwizard",
            "com.android.provision"
    ));

    private static Set<String> essentials;
    private static long essentialsAt;

    /** Tests move the clock. Null on the phone: the phone's own clock and time zone. */
    static Clock clockOverride;

    private Engine() {
    }

    static ZonedDateTime now() {
        return clockOverride != null ? ZonedDateTime.now(clockOverride) : ZonedDateTime.now();
    }

    static long wallNow() {
        return clockOverride != null ? clockOverride.millis() : System.currentTimeMillis();
    }

    /** A schedule that is blocking now, and when it ends (wall clock, epoch milliseconds). */
    public static final class Active {
        public final Schedule schedule;
        public final long endsAt;
        /**
         * Strict mode: until when this block is held, meaning it can't be edited, turned off or called off, and
         * Settings stays locked. 0 when it is not held: strict mode is off, or the block is running only on a stretch
         * that Orders marks as the user's pick.
         */
        public final long heldUntil;

        Active(Schedule schedule, long endsAt, long heldUntil) {
            this.schedule = schedule;
            this.endsAt = endsAt;
            this.heldUntil = heldUntil;
        }
    }

    /** Where the timed apps stand now (Timed has the rules). The times are on the wall clock, epoch milliseconds. */
    public static final class TimedNow {
        /** True if timed apps are being watched: the list is on and has apps. */
        public final boolean watching;
        /** Timed.FREE, Timed.OPEN or Timed.BLOCKED. */
        public final int phase;
        /** OPEN: when the session ends. Otherwise 0. */
        public final long openUntil;
        /** OPEN or BLOCKED: when the block after the session ends and the apps are free again. FREE: 0. */
        public final long blockedUntil;
        /** OPEN or BLOCKED: the minutes that were chosen, and the minutes of the block that follows. */
        public final int minutes;
        public final int block;
        /** The session these belong to, or null. A new session is a new object. */
        public final Timed.Session session;

        TimedNow(boolean watching, int phase, long openUntil, long blockedUntil, Timed.Session session) {
            this.watching = watching;
            this.phase = phase;
            this.openUntil = openUntil;
            this.blockedUntil = blockedUntil;
            this.session = session;
            this.minutes = session != null ? session.minutes : 0;
            this.block = session != null ? session.block : 0;
        }
    }

    /** One look at the phone's rules: the schedules blocking now, and where the timed apps stand. */
    public static final class Look {
        public final List<Active> active;
        public final TimedNow timed;
        private final boolean strict;

        Look(List<Active> active, TimedNow timed, boolean strict) {
            this.active = active;
            this.timed = timed;
            this.strict = strict;
        }

        /**
         * Until when strict mode holds its own switch: the end of a running block it holds, or, from the moment a
         * session of the timed apps starts, the end of the block that follows it. 0 if nothing.
         */
        public long heldUntil() {
            return Math.max(Engine.heldUntil(active), strict && timed.phase != Timed.FREE ? timed.blockedUntil : 0);
        }

        /**
         * Until when strict mode keeps Settings and the app installer locked: while a block it holds runs, the timed
         * apps' block included. During a session nothing is blocked yet, so they stay open. 0 if they are open.
         */
        public long guardUntil() {
            return Math.max(Engine.heldUntil(active), timedGuardUntil());
        }

        /** The part of guardUntil that comes from the timed apps' block. */
        public long timedGuardUntil() {
            return strict && timed.phase == Timed.BLOCKED ? timed.blockedUntil : 0;
        }

        /** Until when strict mode holds this schedule, or 0 if it can be changed. */
        public long heldUntil(String id) {
            Active a = find(active, id);
            return a != null ? a.heldUntil : 0;
        }
    }

    /** Updates the strict-mode locks and returns the schedules that are blocking now. Main thread only. */
    public static List<Active> active(Context context) {
        return look(context).active;
    }

    /** Updates the strict-mode locks and looks at every schedule. Main thread only. */
    public static Look look(Context context) {
        Store st = Store.get(context);
        ZonedDateTime now = now();
        ZonedDateTime minuteStart = now.truncatedTo(ChronoUnit.MINUTES);
        long wallNow = wallNow();
        long elapsed = SystemClock.elapsedRealtime();
        OrdersSync.refresh(context, st, now, wallNow, elapsed);
        refreshLocks(context, st, now, minuteStart, wallNow, elapsed);

        List<Active> out = new ArrayList<>();
        for (Schedule s : st.schedules) {
            long end = s.enabled ? endOf(st, s, now, minuteStart, wallNow) : -1;
            long held = 0;
            if (st.strict) {
                held = s.enabled ? firmEndOf(st, s, now, minuteStart, wallNow) : -1;
                Long until = st.locks.get(s.id);
                if (until != null && until > elapsed) {
                    held = Math.max(held, wallNow + (until - elapsed));
                }
                end = Math.max(end, held);
            }
            if (end > wallNow) {
                out.add(new Active(s, end, held > wallNow ? held : 0));
            }
        }
        return new Look(out, timedNow(st, new Timed.Stamp(wallNow, elapsed, bootCount(context))), st.strict);
    }

    /** Lets the timed apps' waiting rules count when their day has passed, and says where their session stands. */
    private static TimedNow timedNow(Store st, Timed.Stamp stamp) {
        if (Timed.settle(st.timed, stamp)) {
            st.saveTimed();
        }
        boolean watching = st.timed.watching();
        Timed.State state = Timed.state(watching ? st.session : null, stamp);
        if (state.phase == Timed.FREE) {
            if (st.session != null) {
                // Over, or the list was switched off: forget it.
                st.session = null;
                st.saveSession();
            }
            return new TimedNow(watching, Timed.FREE, 0, 0, null);
        }
        return new TimedNow(true, state.phase, state.phase == Timed.OPEN ? stamp.wall + state.openLeft : 0,
                stamp.wall + state.freeIn, st.session);
    }

    static Timed.Stamp stamp(Context context) {
        return new Timed.Stamp(wallNow(), SystemClock.elapsedRealtime(), bootCount(context));
    }

    /** True if this app is on the timed list now. The apps that are never blocked are never timed either. */
    public static boolean timedApp(Context context, String pkg) {
        Store st = Store.get(context);
        return pkg != null && st.timed.watching() && st.timed.apps.containsKey(pkg) && !isEssential(context, pkg);
    }

    /**
     * The answer to "how long?": a session of that many minutes starts now, if none is running and the apps are not
     * blocked. True if it started.
     */
    public static boolean startSession(Context context, int minutes) {
        Store st = Store.get(context);
        Timed.Stamp now = stamp(context);
        Timed.settle(st.timed, now);
        if (!st.timed.watching() || Timed.state(st.session, now).phase != Timed.FREE) {
            return false;
        }
        st.session = Timed.start(st.timed, minutes, now);
        st.saveSession();
        return true;
    }

    /**
     * When this schedule's running block ends (wall clock, epoch milliseconds), or -1 if it is not blocking.
     * A ready-made schedule that follows Orders runs on the hours Orders sent (firm and soft), or on its fixed weekly
     * times while there are none; in strict mode also on what was promised for today (OrdersLink has the rules).
     * Ignores the enabled switch.
     */
    static long endOf(Store st, Schedule s, ZonedDateTime now, ZonedDateTime minuteStart, long wallNow) {
        if (st.follow && Presets.isPreset(s.id)) {
            return OrdersLink.endOf(OrdersSync.source(st, s, now, wallNow), st.promised.get(s.id), wallNow, st.strict);
        }
        int rem = s.remainingMinutes(now);
        return rem >= 0 ? minuteStart.plusMinutes(rem).toInstant().toEpochMilli() : -1;
    }

    /**
     * When the part of this schedule's running block that strict mode holds ends, or -1 if none is running.
     * The same as endOf, without the stretches Orders marks as the user's pick.
     */
    static long firmEndOf(Store st, Schedule s, ZonedDateTime now, ZonedDateTime minuteStart, long wallNow) {
        if (st.follow && Presets.isPreset(s.id)) {
            return OrdersLink.endOf(OrdersSync.firm(st, s, now, wallNow), st.promised.get(s.id), wallNow, st.strict);
        }
        return endOf(st, s, now, minuteStart, wallNow);
    }

    /**
     * Strict mode keeps a lock per running schedule on the clock that counts time since boot.
     * Changing the phone's date or time does not move that clock, so it does not end a block early.
     */
    private static void refreshLocks(Context context, Store st, ZonedDateTime now, ZonedDateTime minuteStart,
                                     long wallNow, long elapsed) {
        if (!st.strict) {
            if (!st.locks.isEmpty()) {
                st.locks.clear();
                st.saveLocks();
            }
            return;
        }
        boolean changed = false;
        int boot = bootCount(context);
        if (boot != st.lockBoot) {
            st.locks.clear();
            st.lockBoot = boot;
            changed = true;
        }
        Set<String> ids = new HashSet<>();
        for (Schedule s : st.schedules) {
            ids.add(s.id);
            if (!s.enabled) {
                continue;
            }
            long endWall = firmEndOf(st, s, now, minuteStart, wallNow);
            if (endWall < 0) {
                continue;
            }
            long until = elapsed + Math.min(MAX_LOCK_MS, Math.max(0, endWall - wallNow));
            Long old = st.locks.get(s.id);
            if (old == null || until > old + 5000) {
                st.locks.put(s.id, until);
                changed = true;
            }
        }
        for (Iterator<Map.Entry<String, Long>> it = st.locks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() <= elapsed || !ids.contains(e.getKey())) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            st.saveLocks();
        }
    }

    private static int bootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT);
        } catch (Exception e) {
            return -1;
        }
    }

    public static long latestEnd(List<Active> active) {
        long end = 0;
        for (Active a : active) {
            end = Math.max(end, a.endsAt);
        }
        return end;
    }

    /** Until when strict mode holds anything that is running now, or 0 if nothing is held. */
    public static long heldUntil(List<Active> active) {
        long end = 0;
        for (Active a : active) {
            end = Math.max(end, a.heldUntil);
        }
        return end;
    }

    /** The held schedule that is held the longest, or null. */
    public static Active latestHeld(List<Active> active) {
        Active best = null;
        for (Active a : active) {
            if (a.heldUntil > 0 && (best == null || a.heldUntil > best.heldUntil)) {
                best = a;
            }
        }
        return best;
    }

    /** The running schedule that ends last, or null. */
    public static Active latest(List<Active> active) {
        Active best = null;
        for (Active a : active) {
            if (best == null || a.endsAt > best.endsAt) {
                best = a;
            }
        }
        return best;
    }

    public static Active find(List<Active> active, String id) {
        for (Active a : active) {
            if (a.schedule.id.equals(id)) {
                return a;
            }
        }
        return null;
    }

    /** True if strict mode holds this schedule now, so it cannot be changed. */
    public static boolean isLocked(Context context, String id) {
        return look(context).heldUntil(id) > 0;
    }

    /** The running schedule that blocks this app and ends last, or null if the app is free. */
    public static Active blocking(Context context, List<Active> active, String pkg) {
        if (pkg == null || active.isEmpty() || isEssential(context, pkg)) {
            return null;
        }
        Active best = null;
        for (Active a : active) {
            boolean listed = a.schedule.apps.contains(pkg);
            if (ScheduleMath.blocks(a.schedule.allowMode, listed) && (best == null || a.endsAt > best.endsAt)) {
                best = a;
            }
        }
        return best;
    }

    public static synchronized boolean isEssential(Context context, String pkg) {
        long t = SystemClock.elapsedRealtime();
        if (essentials == null || t - essentialsAt > ESSENTIALS_TTL_MS) {
            essentials = loadEssentials(context);
            essentialsAt = t;
        }
        return essentials.contains(pkg);
    }

    private static Set<String> loadEssentials(Context context) {
        Set<String> set = new HashSet<>(Arrays.asList(ALWAYS_ALLOWED));
        set.add(context.getPackageName());
        PackageManager pm = context.getPackageManager();
        Set<String> launchers = new HashSet<>();
        addHandlers(pm, launchers, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        launchers.removeAll(NOT_LAUNCHERS);
        set.addAll(launchers);
        addHandlers(pm, set, new Intent(AlarmClock.ACTION_SHOW_ALARMS));
        addHandlers(pm, set, new Intent(Intent.ACTION_DIAL));
        try {
            TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && tm.getDefaultDialerPackage() != null) {
                set.add(tm.getDefaultDialerPackage());
            }
        } catch (Exception ignored) {
            // No telephony.
        }
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    set.add(info.getPackageName());
                }
            }
        } catch (Exception ignored) {
            // No keyboards listed.
        }
        return set;
    }

    private static void addHandlers(PackageManager pm, Set<String> out, Intent intent) {
        try {
            List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
            for (ResolveInfo r : list) {
                if (r.activityInfo != null) {
                    out.add(r.activityInfo.packageName);
                }
            }
        } catch (Exception ignored) {
            // Nothing found.
        }
    }
}
