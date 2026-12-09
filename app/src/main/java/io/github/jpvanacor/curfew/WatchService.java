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
 * Runs in the background with a small notification. While a schedule runs or the timed apps are on, it checks which
 * app is open (Usage access) about twice a second. When that app is blocked, it covers it and goes to the home screen
 * (Display over other apps). When it is a timed app and no session is running, it covers it with the question
 * "how long?" and starts the session with the answer. Curfew has no Accessibility access, so banking apps don't
 * take it for a remote-control scam app.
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
    /** "How long?" left without an answer for this long goes to the home screen: no watching or listening under it. */
    static final long ASK_TIMEOUT_MS = 20_000;
    /** A session says so when this much of it is left, for this long. */
    static final long WARN_MS = 60_000;
    private static final long BANNER_MS = 6_000;
    private static final int COVER_COLOR = 0xF2101418;
    private static final int BANNER_COLOR = 0xF2B3261E;

    private static volatile WatchService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private UsageStatsManager usage;
    private WindowManager windowManager;
    private KeyguardManager keyguard;
    private boolean screenOn = true;

    /** The app that came to the front last, from the usage events. */
    private String foreground;
    private long foregroundAt;
    private long queriedUntil;

    private View cover;
    private String coverKey;
    private long coverShownAt;
    private long lastHomeAt;
    private String notice = "";
    /** The strip that says a session is about to end, and the session it was last shown for. */
    private View banner;
    private Timed.Session warned;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long wait = check();
            handler.removeCallbacks(this);
            handler.postDelayed(this, wait);
        }
    };

    private final Runnable homeTask = this::goHome;
    private final Runnable bannerTask = this::hideBanner;

    private final BroadcastReceiver systemEvents = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                screenOn = false;
                hideCover();
                hideBanner();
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
        hideBanner();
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
            hideBanner();
            updateNotice("Blocking is off: open Curfew to allow its permissions");
            return SLOW_MS;
        }
        Engine.Look look = Engine.look(this);
        List<Engine.Active> active = look.active;
        Engine.TimedNow timed = look.timed;
        updateNotice(status(look));
        if (!screenOn || (active.isEmpty() && !timed.watching)) {
            hideCover();
            hideBanner();
            return SLOW_MS;
        }
        updateForeground();
        String pkg = foreground;
        Engine.Active reason = Engine.blocking(this, active, pkg);
        boolean guard = false;
        long timedGuard = 0;
        if (reason == null && pkg != null && Engine.GUARDED.contains(pkg)) {
            // Strict mode: Settings and the app installer are locked while a block is held.
            Engine.Active held = Engine.latestHeld(active);
            if (held != null) {
                reason = held;
                guard = true;
            } else {
                timedGuard = look.timedGuardUntil();
            }
        }
        boolean isTimed = reason == null && timedGuard == 0 && Engine.timedApp(this, pkg);
        if (reason != null) {
            String time = Ui.when(this, guard ? reason.heldUntil : reason.endsAt);
            showBlock(pkg + "|" + guard, guard, appName(pkg) + (guard ? " is locked" : " is blocked"),
                    guard ? "Strict mode is on. Settings and the app installer stay locked until " + time + "."
                            : "Free again at " + time + ".",
                    "Schedule: " + reason.schedule.name);
        } else if (timedGuard > 0) {
            showBlock(pkg + "|timed guard", true, appName(pkg) + " is locked",
                    "Strict mode is on. Settings and the app installer stay locked until "
                            + Ui.when(this, timedGuard) + ".", "Timed apps");
        } else if (isTimed && timed.phase == Timed.BLOCKED) {
            showBlock(pkg + "|timed", false, appName(pkg) + " is blocked",
                    "Your " + ScheduleMath.duration(timed.minutes) + " are over. Timed apps are free again at "
                            + Ui.when(this, timed.blockedUntil) + ".", "Timed apps");
        } else if (isTimed && timed.phase == Timed.FREE) {
            // On the lock screen there is nobody to ask yet.
            if (!phoneLocked()) {
                showAsk(pkg);
            }
        } else if (cover != null && (isAsk() || SystemClock.uptimeMillis() - coverShownAt >= MIN_SHOW_MS)) {
            hideCover();
        }
        if (isTimed && timed.phase == Timed.OPEN) {
            warn(timed);
        } else if (banner != null && !isTimed) {
            hideBanner();
        }
        return FAST_MS;
    }

    private boolean phoneLocked() {
        try {
            return keyguard != null && keyguard.isKeyguardLocked();
        } catch (Exception e) {
            return false;
        }
    }

    /** The notification's line: what is blocking, and where the timed apps stand. */
    private String status(Engine.Look look) {
        StringBuilder sb = new StringBuilder();
        if (!look.active.isEmpty()) {
            sb.append("Running: ").append(names(look.active)).append(" until ")
                    .append(Ui.when(this, Engine.latestEnd(look.active)));
        }
        Engine.TimedNow t = look.timed;
        if (t.phase != Timed.FREE) {
            sb.append(sb.length() > 0 ? " · " : "").append(t.phase == Timed.OPEN
                    ? "Timed apps: " + ScheduleMath.left(t.openUntil - Engine.wallNow()) + " left, then blocked until "
                    : "Timed apps blocked until ").append(Ui.when(this, t.blockedUntil));
        }
        if (sb.length() > 0) {
            return sb.toString();
        }
        return t.watching ? "No block running. Timed apps ask before they open." : "No block running";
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

    /** Covers the app in front and goes to the home screen. key: what the cover is for; the same one is not built twice. */
    private void showBlock(String key, boolean guard, String title, String body, String from) {
        long now = SystemClock.uptimeMillis();
        if (cover != null && key.equals(coverKey)) {
            if (now - lastHomeAt >= HOME_RETRY_MS) {
                goHome();
            }
            return;
        }
        hideCover();
        hideBanner();
        if (!addCover(buildBlock(title, body, from), key)) {
            // No cover allowed: still try to leave the app.
            goHome();
            return;
        }
        lastHomeAt = now;
        handler.postDelayed(homeTask, guard ? 0 : HOME_DELAY_MS);
    }

    /**
     * Covers a timed app with the question. The app stays where it is underneath: an answer uncovers it. With no
     * answer for a while, Curfew goes to the home screen.
     */
    private void showAsk(String pkg) {
        String key = pkg + "|ask";
        if (cover != null && key.equals(coverKey)) {
            return;
        }
        hideCover();
        hideBanner();
        if (addCover(buildAsk(pkg), key)) {
            handler.postDelayed(homeTask, ASK_TIMEOUT_MS);
        }
    }

    private boolean isAsk() {
        return coverKey != null && coverKey.endsWith("|ask");
    }

    private boolean addCover(View view, String key) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        try {
            windowManager.addView(view, lp);
        } catch (Exception e) {
            return false;
        }
        cover = view;
        coverKey = key;
        coverShownAt = SystemClock.uptimeMillis();
        handler.removeCallbacks(homeTask);
        return true;
    }

    private View buildBlock(String titleText, String bodyText, String fromText) {
        Context ui = new ContextThemeWrapper(this, R.style.BlockTheme);
        LinearLayout root = Ui.column(ui, 32);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(COVER_COLOR);

        TextView title = Ui.title(ui, titleText);
        title.setGravity(Gravity.CENTER);
        root.addView(title, Ui.fullWidth(ui, 0, 12));

        TextView body = Ui.body(ui, bodyText);
        body.setGravity(Gravity.CENTER);
        root.addView(body, Ui.fullWidth(ui, 0, 4));

        TextView from = Ui.small(ui, fromText);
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

    private View buildAsk(String pkg) {
        Context ui = new ContextThemeWrapper(this, R.style.BlockTheme);
        Timed.Rules rules = Store.get(this).timed;
        LinearLayout root = Ui.column(ui, 32);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(COVER_COLOR);

        TextView title = Ui.title(ui, "How long on " + appName(pkg) + "?");
        title.setGravity(Gravity.CENTER);
        root.addView(title, Ui.fullWidth(ui, 0, 12));

        TextView body = Ui.body(ui, "The time runs on the clock for all your timed apps, in the app or not. "
                + "When it is over they are blocked for " + ScheduleMath.duration(rules.block) + ".");
        body.setGravity(Gravity.CENTER);
        root.addView(body, Ui.fullWidth(ui, 0, 16));

        for (int minutes : Timed.choices(rules.limit)) {
            Button b = new Button(ui);
            b.setText(ScheduleMath.duration(minutes));
            b.setAllCaps(false);
            b.setOnClickListener(v -> {
                Engine.startSession(this, minutes);
                hideCover();
                lookNow();
            });
            root.addView(b, Ui.fullWidth(ui, 4, 0));
        }

        Button no = new Button(ui);
        no.setText("Not now");
        no.setAllCaps(false);
        // The question stays until the app is left, so the app is not seen in between.
        no.setOnClickListener(v -> goHome());
        root.addView(no, Ui.fullWidth(ui, 20, 0));
        return root;
    }

    /** Once in each session, when a minute of it is left and a timed app is in front: a strip at the top says so. */
    private void warn(Engine.TimedNow timed) {
        long left = timed.openUntil - Engine.wallNow();
        if (timed.session == warned || left > WARN_MS || timed.minutes * Timed.MINUTE <= WARN_MS) {
            return;
        }
        warned = timed.session;
        hideBanner();
        Context ui = new ContextThemeWrapper(this, R.style.BlockTheme);
        long seconds = Math.max(1, (left + 999) / 1000);
        TextView text = Ui.body(ui, (seconds >= 55 ? "1 minute" : seconds + " seconds")
                + " left. Then your timed apps are blocked until " + Ui.when(this, timed.blockedUntil) + ".");
        text.setGravity(Gravity.CENTER);
        text.setTextColor(0xFFFFFFFF);
        text.setBackgroundColor(BANNER_COLOR);
        int pad = Ui.dp(ui, 14);
        text.setPadding(pad, Ui.dp(ui, 36), pad, pad);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP;
        // Since Android 12 a tap does not reach the app under another app's window unless that window lets enough
        // of it show through. The strip is not there to be tapped: it stays see-through enough for taps to pass.
        lp.alpha = 0.8f;
        try {
            windowManager.addView(text, lp);
        } catch (Exception e) {
            return;
        }
        banner = text;
        handler.removeCallbacks(bannerTask);
        handler.postDelayed(bannerTask, BANNER_MS);
    }

    private void hideBanner() {
        handler.removeCallbacks(bannerTask);
        if (banner != null) {
            try {
                windowManager.removeView(banner);
            } catch (Exception ignored) {
                // Already removed.
            }
        }
        banner = null;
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
