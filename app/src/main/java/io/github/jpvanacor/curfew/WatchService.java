package io.github.jpvanacor.curfew;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Runs in the background with a small notification. While a schedule runs, it checks which app is open
 * (Usage access) about twice a second. When that app is blocked, it covers it and goes to the home screen
 * (Display over other apps). While a schedule with an allowance is in one of its times, the same looks count the
 * time its apps are in front. Curfew has no Accessibility access, so banking apps don't take it for a
 * remote-control scam app.
 */
public class WatchService extends Service {
    private static final String CHANNEL = "status";
    private static final int NOTICE_ID = 1;
    private static final long FAST_MS = 600;
    private static final long SLOW_MS = 15_000;
    private static final long MIN_SHOW_MS = 2_500;
    private static final long HOME_DELAY_MS = 700;
    private static final long HOME_RETRY_MS = 3_000;
    private static final long LOOK_BACK_MS = 6L * 60 * 60 * 1000;
    /** What was used of an allowance is written at most this often while it is being counted. */
    private static final long USAGE_SAVE_MS = 15_000;
    private static final int COVER_COLOR = 0xF2101418;

    private static volatile WatchService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private UsageStatsManager usage;
    private WindowManager windowManager;
    private KeyguardManager keyguard;
    private boolean screenOn = true;

    /** Allowances: turns the looks into time spent, and when that was last written. */
    private final Ticker ticker = new Ticker();
    private long usageSavedAt;

    /** The app that came to the front last, from the usage events. */
    private String foreground;
    private long foregroundAt;
    private long queriedUntil;

    private View cover;
    private String coverKey;
    private long coverShownAt;
    private long lastHomeAt;
    private String notice = "";

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long wait = check();
            handler.removeCallbacks(this);
            handler.postDelayed(this, wait);
        }
    };

    private final Runnable homeTask = this::goHome;

    private final BroadcastReceiver systemEvents = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                screenOn = false;
                hideCover();
            } else if (Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
                // The usage events carry clock times: start reading them again.
                queriedUntil = 0;
                foregroundAt = 0;
            } else {
                screenOn = true;
            }
            lookNow();
        }
    };

    public static boolean isRunning() {
        return instance != null;
    }

    /** Starts the watcher if Curfew has its permissions, or makes it look again now. */
    public static void start(Context context) {
        if (!Permissions.ready(context)) {
            return;
        }
        WatchService s = instance;
        if (s != null) {
            s.handler.post(s::lookNow);
            return;
        }
        try {
            context.startForegroundService(new Intent(context, WatchService.class));
        } catch (Exception ignored) {
            // Not allowed from here: it starts the next time Curfew is opened or the phone restarts.
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        usage = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        screenOn = pm == null || pm.isInteractive();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(systemEvents, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(systemEvents, filter);
        }
        showNotice("Watching your schedules");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        showNotice(notice.isEmpty() ? "Watching your schedules" : notice);
        lookNow();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        handler.removeCallbacksAndMessages(null);
        hideCover();
        saveUsage(true);
        try {
            unregisterReceiver(systemEvents);
        } catch (Exception ignored) {
            // Already gone.
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void lookNow() {
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    /** One look at the phone. Returns how long to wait before the next one. */
    private long check() {
        if (!Permissions.ready(this)) {
            hideCover();
            ticker.pause();
            updateNotice("Blocking is off: open Curfew to allow its permissions");
            return SLOW_MS;
        }
        Engine.Look look = Engine.look(this);
        List<Engine.Active> active = look.active;
        updateNotice(status(look));
        if (!screenOn || (active.isEmpty() && look.metered.isEmpty())) {
            hideCover();
            ticker.pause();
            saveUsage(true);
            return SLOW_MS;
        }
        updateForeground();
        String pkg = foreground;
        Engine.Active reason = Engine.blocking(this, active, pkg);
        boolean guard = false;
        if (reason == null && pkg != null && Engine.GUARDED.contains(pkg)) {
            // Strict mode: Settings and the app installer are locked while a block is held.
            Engine.Active held = Engine.latestHeld(active);
            if (held != null) {
                reason = held;
                guard = true;
            }
        }
        if (reason != null) {
            showCover(pkg, reason, guard);
        } else if (cover != null && SystemClock.uptimeMillis() - coverShownAt >= MIN_SHOW_MS) {
            hideCover();
        }
        // An allowance: its apps are timed while one is in front and free, with the screen on and the phone unlocked.
        boolean timed = reason == null && Engine.timed(this, look.metered, pkg) && !phoneLocked();
        long spent = ticker.step(SystemClock.elapsedRealtime(), timed);
        if (spent > 0 && Engine.count(this, look.metered, pkg, spent)) {
            // An allowance just ran out: keep that, and look again at once so the app is covered.
            saveUsage(true);
            return 0;
        }
        saveUsage(false);
        return FAST_MS;
    }

    private boolean phoneLocked() {
        try {
            return keyguard != null && keyguard.isKeyguardLocked();
        } catch (Exception e) {
            return false;
        }
    }

    /** Writes what was used of the allowances, if it changed: now, or only when it was not written for a while. */
    private void saveUsage(boolean now) {
        Store st = Store.get(this);
        if (!st.usageDirty()) {
            return;
        }
        long t = SystemClock.elapsedRealtime();
        if (now || t - usageSavedAt >= USAGE_SAVE_MS) {
            st.saveUsage(Engine.now().toLocalDate().toEpochDay());
            usageSavedAt = t;
        }
    }

    /** The notification's line: what is blocking, and what is left of the allowances being counted. */
    private String status(Engine.Look look) {
        StringBuilder sb = new StringBuilder();
        if (!look.active.isEmpty()) {
            sb.append("Running: ").append(names(look.active)).append(" until ")
                    .append(Ui.when(this, Engine.latestEnd(look.active)));
        }
        for (Engine.Metered m : look.metered) {
            sb.append(sb.length() > 0 ? " · " : "").append(m.schedule.name).append(": ")
                    .append(ScheduleMath.left(m.leftMs)).append(" left");
        }
        return sb.length() == 0 ? "No block running" : sb.toString();
    }

    /** Reads the usage events since the last look and keeps the app that came to the front last. */
    @SuppressWarnings("deprecation")
    private void updateForeground() {
        long now = Engine.wallNow();
        if (queriedUntil > now + 1000) {
            // The clock went back.
            queriedUntil = 0;
            foregroundAt = 0;
        }
        long from = queriedUntil == 0 ? now - LOOK_BACK_MS : Math.max(queriedUntil - 2000, now - LOOK_BACK_MS);
        UsageEvents events;
        try {
            events = usage.queryEvents(from, now);
        } catch (Exception e) {
            return;
        }
        if (events == null) {
            return;
        }
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND && e.getTimeStamp() >= foregroundAt) {
                foreground = e.getPackageName();
                foregroundAt = e.getTimeStamp();
            }
        }
        queriedUntil = now;
    }

    private void showCover(String pkg, Engine.Active reason, boolean guard) {
        long now = SystemClock.uptimeMillis();
        String key = pkg + "|" + guard;
        if (cover != null && key.equals(coverKey)) {
            if (now - lastHomeAt >= HOME_RETRY_MS) {
                goHome();
            }
            return;
        }
        hideCover();
        View view = buildCover(pkg, reason, guard);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        try {
            windowManager.addView(view, lp);
        } catch (Exception e) {
            // No cover allowed: still try to leave the app.
            goHome();
            return;
        }
        cover = view;
        coverKey = key;
        coverShownAt = now;
        lastHomeAt = now;
        handler.removeCallbacks(homeTask);
        handler.postDelayed(homeTask, guard ? 0 : HOME_DELAY_MS);
    }

    private View buildCover(String pkg, Engine.Active reason, boolean guard) {
        Context ui = new ContextThemeWrapper(this, R.style.BlockTheme);
        LinearLayout root = Ui.column(ui, 32);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(COVER_COLOR);
        String time = Ui.when(this, guard ? reason.heldUntil : reason.endsAt);

        TextView title = Ui.title(ui, appName(pkg) + (guard ? " is locked" : " is blocked"));
        title.setGravity(Gravity.CENTER);
        root.addView(title, Ui.fullWidth(ui, 0, 12));

        TextView body = Ui.body(ui, guard
                ? "Strict mode is on. Settings and the app installer stay locked until " + time + "."
                : reason.schedule.limited()
                ? "This time's allowance (" + ScheduleMath.duration(reason.schedule.limitMinutes) + ") is used up. "
                + "Free again at " + time + "."
                : "Free again at " + time + ".");
        body.setGravity(Gravity.CENTER);
        root.addView(body, Ui.fullWidth(ui, 0, 4));

        TextView from = Ui.small(ui, "Schedule: " + reason.schedule.name);
        from.setGravity(Gravity.CENTER);
        root.addView(from, Ui.fullWidth(ui, 0, 24));

        Button home = new Button(ui);
        home.setText("Go to the home screen");
        home.setOnClickListener(v -> {
            goHome();
            hideCover();
        });
        root.addView(home, Ui.fullWidth(ui, 8, 0));
        return root;
    }

    private void hideCover() {
        handler.removeCallbacks(homeTask);
        if (cover != null) {
            try {
                windowManager.removeView(cover);
            } catch (Exception ignored) {
                // Already removed.
            }
        }
        cover = null;
        coverKey = null;
    }

    private void goHome() {
        lastHomeAt = SystemClock.uptimeMillis();
        try {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {
            // The cover stays until the app is left.
        }
    }

    private String appName(String pkg) {
        if (pkg == null) {
            return "This app";
        }
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private static String names(List<Engine.Active> active) {
        StringBuilder sb = new StringBuilder();
        for (Engine.Active a : active) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(a.schedule.name);
        }
        return sb.toString();
    }

    private void showNotice(String text) {
        notice = text;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Curfew status", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        Notification n = buildNotice(text);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTICE_ID, n);
            }
        } catch (Exception e) {
            stopSelf();
        }
    }

    private void updateNotice(String text) {
        if (text.equals(notice)) {
            return;
        }
        notice = text;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTICE_ID, buildNotice(text));
        }
    }

    private Notification buildNotice(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_curfew)
                .setContentTitle("Curfew")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }
}
