package io.github.jpvanacor.curfew;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Watches which app is on screen. When a running schedule blocks it, goes to the home screen
 * and shows the block screen. In strict mode it also closes Settings pages that show Curfew.
 */
public class BlockerService extends AccessibilityService {
    private static final long NORMAL_TICK_MS = 10_000;
    private static final long GUARD_TICK_MS = 1_000;
    private static final long REPEAT_GAP_MS = 1_000;

    private static volatile BlockerService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String lastEventPackage;
    private String lastActedPackage;
    private long lastActedAt;
    private boolean checkPending;
    private boolean watchingSettings;

    private final Runnable check = () -> {
        checkPending = false;
        checkNow();
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            checkNow();
            handler.postDelayed(this, watchingSettings ? GUARD_TICK_MS : NORMAL_TICK_MS);
        }
    };

    public static boolean isRunning() {
        return instance != null;
    }

    /** Asks the running service to look again soon, after a schedule changed. */
    public static void poke() {
        BlockerService s = instance;
        if (s != null) {
            s.handler.post(() -> s.scheduleCheck(0));
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence p = event.getPackageName();
            if (p != null) {
                lastEventPackage = p.toString();
            }
            scheduleCheck(50);
        } else if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            scheduleCheck(100);
        }
    }

    @Override
    public void onInterrupt() {
        // Nothing to stop.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        stop();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        stop();
        super.onDestroy();
    }

    private void stop() {
        if (instance == this) {
            instance = null;
        }
        handler.removeCallbacksAndMessages(null);
        checkPending = false;
    }

    private void scheduleCheck(long delayMs) {
        if (checkPending) {
            return;
        }
        checkPending = true;
        handler.postDelayed(check, delayMs);
    }

    private void checkNow() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) {
            watchingSettings = false;
            return;
        }
        List<Engine.Active> active = Engine.active(this);
        if (active.isEmpty()) {
            watchingSettings = false;
            return;
        }
        Set<String> visible = visibleApps();
        if (visible.isEmpty() && lastEventPackage != null) {
            visible.add(lastEventPackage);
        }
        for (String pkg : visible) {
            Engine.Active a = Engine.blocking(this, active, pkg);
            if (a != null) {
                act(pkg, a, false);
                return;
            }
        }
        boolean watching = false;
        if (Store.get(this).strict) {
            for (String pkg : visible) {
                if (!Engine.GUARDED.contains(pkg)) {
                    continue;
                }
                watching = true;
                if (showsCurfew(pkg)) {
                    Engine.Active last = active.get(0);
                    for (Engine.Active a : active) {
                        if (a.endsAt > last.endsAt) {
                            last = a;
                        }
                    }
                    act(pkg, last, true);
                    break;
                }
            }
        }
        watchingSettings = watching;
    }

    /** Packages of the app windows on screen now (two in split screen). */
    private Set<String> visibleApps() {
        Set<String> out = new LinkedHashSet<>();
        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (Exception e) {
            return out;
        }
        if (windows == null) {
            return out;
        }
        for (AccessibilityWindowInfo w : windows) {
            // Going home does not close a picture-in-picture window, so acting on it would repeat forever.
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode()) {
                continue;
            }
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) {
                continue;
            }
            CharSequence p = root.getPackageName();
            if (p != null) {
                out.add(p.toString());
            }
        }
        return out;
    }

    /** True if a window of this package shows the name Curfew (its App info, Accessibility page, uninstall box). */
    private boolean showsCurfew(String pkg) {
        String name = getString(R.string.app_name);
        String lower = name.toLowerCase(Locale.ROOT);
        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (Exception e) {
            return false;
        }
        if (windows == null) {
            return false;
        }
        for (AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) {
                continue;
            }
            CharSequence p = root.getPackageName();
            if (p == null || !pkg.contentEquals(p)) {
                continue;
            }
            CharSequence title = w.getTitle();
            if (title != null && title.toString().toLowerCase(Locale.ROOT).contains(lower)) {
                return true;
            }
            List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(name);
            if (found != null && !found.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void act(String pkg, Engine.Active reason, boolean guard) {
        long now = SystemClock.elapsedRealtime();
        if (pkg.equals(lastActedPackage) && now - lastActedAt < REPEAT_GAP_MS) {
            // Just acted on this app; look again when the gap is over.
            scheduleCheck(REPEAT_GAP_MS - (now - lastActedAt) + 50);
            return;
        }
        lastActedPackage = pkg;
        lastActedAt = now;
        if (guard) {
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
        performGlobalAction(GLOBAL_ACTION_HOME);
        final Intent intent = new Intent(this, BlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(BlockActivity.EXTRA_PACKAGE, pkg)
                .putExtra(BlockActivity.EXTRA_UNTIL, reason.endsAt)
                .putExtra(BlockActivity.EXTRA_SCHEDULE, reason.schedule.name)
                .putExtra(BlockActivity.EXTRA_GUARD, guard);
        handler.postDelayed(() -> {
            try {
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, guard ? "Locked by Curfew" : "Blocked by Curfew", Toast.LENGTH_SHORT).show();
            }
        }, 250);
    }
}
