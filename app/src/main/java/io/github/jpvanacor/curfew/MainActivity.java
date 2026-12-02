package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Status, strict mode, Follow Orders and the list of schedules. */
public class MainActivity extends Activity {
    private static final long REFRESH_MS = 20_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ScrollView scroll;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        // Opening Curfew asks Orders for its hours again, and the screen is drawn again when they arrive.
        OrdersSync.changed();
        OrdersSync.listen(this::render);
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        OrdersSync.listen(null);
        handler.removeCallbacks(refresh);
    }

    private void render() {
        final int keepScroll = scroll != null ? scroll.getScrollY() : 0;
        Store st = Store.get(this);
        Engine.Look look = Engine.look(this);
        List<Engine.Active> active = look.active;
        // Strict mode holds schedules and its own switch until lockEnd, and Settings until guardEnd.
        long lockEnd = look.heldUntil();
        long guardEnd = Engine.heldUntil(active);
        boolean locked = lockEnd > 0;

        scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this, 20);
        scroll.addView(root);

        root.addView(Ui.title(this, getString(R.string.app_name)));
        addStatus(root);

        if (!active.isEmpty() || !look.metered.isEmpty()) {
            root.addView(Ui.section(this, "Running now"));
            for (Engine.Active a : active) {
                TextView t = Ui.body(this, a.schedule.name + " until " + Ui.when(this, a.endsAt)
                        + (a.schedule.limited() ? " (allowance used up)" : ""));
                t.setTextColor(Ui.GREEN);
                root.addView(t);
            }
            for (Engine.Metered m : look.metered) {
                root.addView(Ui.body(this, m.schedule.name + ": " + ScheduleMath.left(m.leftMs) + " left until "
                        + Ui.when(this, m.endsAt)));
            }
        }

        root.addView(Ui.section(this, "Strict mode"));
        Switch strict = new Switch(this);
        strict.setText(st.strict ? (locked ? "On, locked" : "On") : "Off");
        strict.setChecked(st.strict);
        strict.setOnCheckedChangeListener((button, on) -> onStrictSwitch(on));
        root.addView(strict, Ui.fullWidth(this, 0, 4));
        root.addView(Ui.small(this, strictHelp(st.strict, lockEnd, guardEnd)));

        root.addView(Ui.section(this, "Follow Orders"));
        Switch follow = new Switch(this);
        follow.setText(st.follow ? "On" : "Off");
        follow.setChecked(st.follow);
        follow.setOnCheckedChangeListener((button, on) -> onFollowSwitch(on));
        root.addView(follow, Ui.fullWidth(this, 0, 4));
        root.addView(Ui.small(this, followHelp(st)));

        root.addView(Ui.section(this, "Schedules"));
        if (st.schedules.isEmpty()) {
            root.addView(Ui.small(this, "No schedules yet. Add one below."));
        }
        for (Schedule s : st.schedules) {
            Engine.Active running = Engine.find(active, s.id);
            root.addView(card(s, running, running != null && running.heldUntil > 0, look.metered(s.id)),
                    Ui.fullWidth(this, 0, 10));
        }

        Button add = new Button(this);
        add.setText("Add schedule");
        add.setOnClickListener(v -> startActivity(new Intent(this, ScheduleActivity.class)));
        root.addView(add, Ui.fullWidth(this, 6, 0));

        addPresets(root, st);

        root.addView(Ui.small(this, "Calls, the home screen, the keyboard and alarms are never blocked."),
                Ui.fullWidth(this, 16, 0));

        setContentView(scroll);
        final ScrollView current = scroll;
        current.post(() -> current.scrollTo(0, keepScroll));
    }

    private void addStatus(LinearLayout root) {
        boolean usage = Permissions.usageAccess(this);
        boolean overlay = Permissions.overlay(this);
        if (usage && overlay) {
            WatchService.start(this);
            boolean running = WatchService.isRunning();
            TextView on = Ui.body(this, running ? "Blocking is on" : "Blocking is starting");
            on.setTextColor(running ? Ui.GREEN : Ui.RED);
            root.addView(on);
            if (isXiaomi()) {
                root.addView(Ui.small(this, "Xiaomi phones stop apps in the background. In App info, turn Autostart on, "
                        + "set Battery saver to \"No restrictions\", and in Other permissions allow "
                        + "\"Display pop-up windows while running in the background\"."), Ui.fullWidth(this, 4, 0));
                addAppInfoButton(root);
            }
            return;
        }
        TextView off = Ui.body(this, "Blocking is off");
        off.setTextColor(Ui.RED);
        root.addView(off);
        root.addView(Ui.small(this, "Curfew needs two permissions. It doesn't use Accessibility, so banking apps don't flag it."));
        if (!usage) {
            root.addView(Ui.small(this, "Usage access: lets Curfew see which app is open. Find Curfew in the list and turn it on."),
                    Ui.fullWidth(this, 10, 0));
            Button b = new Button(this);
            b.setText("Allow usage access");
            b.setOnClickListener(v -> open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            root.addView(b, Ui.fullWidth(this, 4, 0));
        }
        if (!overlay) {
            root.addView(Ui.small(this, "Display over other apps: lets Curfew cover a blocked app."),
                    Ui.fullWidth(this, 10, 0));
            Button b = new Button(this);
            b.setText("Allow display over other apps");
            b.setOnClickListener(v -> open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()))));
            root.addView(b, Ui.fullWidth(this, 4, 0));
        }
        root.addView(Ui.small(this, "If a switch is greyed out or says \"Restricted setting\": open App info, "
                + "tap ⋮ at the top right, choose \"Allow restricted settings\", then try again."),
                Ui.fullWidth(this, 10, 0));
        addAppInfoButton(root);
    }

    private void addAppInfoButton(LinearLayout root) {
        Button info = new Button(this);
        info.setText("Open App info");
        info.setOnClickListener(v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        root.addView(info, Ui.fullWidth(this, 6, 0));
    }

    private static boolean isXiaomi() {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        return maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco");
    }

    /**
     * @param lockEnd  until when strict mode holds a schedule and its own switch, or 0
     * @param guardEnd until when it holds a running block, and with it Settings and the app installer, or 0
     */
    private String strictHelp(boolean strict, long lockEnd, long guardEnd) {
        if (!strict) {
            return "Off: you can edit or turn off any schedule at any time.\n"
                    + "On: while a schedule runs, you can't edit, turn off or delete it, turn strict mode off, "
                    + "or open Settings and the app installer. Changing the phone's clock won't end a block early.\n"
                    + "A schedule with an allowance can't be changed for the whole of its time; Settings and the app "
                    + "installer lock only once its minutes are used up.";
        }
        if (lockEnd > 0 && guardEnd >= lockEnd) {
            return "Locked until " + Ui.when(this, lockEnd) + ". Running schedules, this switch, Settings and "
                    + "the app installer unlock when the block ends.";
        }
        if (lockEnd > 0) {
            return "Locked until " + Ui.when(this, lockEnd) + ": a schedule with an allowance is in its time, so it and "
                    + "this switch can't be changed. " + (guardEnd > 0
                    ? "Settings and the app installer are locked until " + Ui.when(this, guardEnd) + "."
                    : "Settings and the app installer stay open while minutes are left.");
        }
        return "On: each schedule locks while it runs, and so do Settings and the app installer. A schedule with an "
                + "allowance locks for the whole of its time; Settings and the app installer only once its minutes are "
                + "used up.";
    }

    private String followHelp(Store st) {
        if (!st.follow) {
            return "Off: Study, Screens off and Work run at their fixed weekly times.\n"
                    + "On: they run at the hours the Orders of the Day app plans for each day. The wake ladder, the "
                    + "work timer, days off and one-off events move those hours, and Curfew moves with them.";
        }
        String text;
        if (OrdersSync.hasOrders(st, Engine.wallNow())) {
            text = "On: hours from Orders, last sent " + sent(st.ordersAt) + ".";
        } else if (st.ordersAt > 0) {
            text = "On, but Orders last sent its hours " + sent(st.ordersAt) + ". Open Orders of the Day so it sends "
                    + "them again. Until then the fixed weekly times are used.";
        } else {
            text = "On, but Orders hasn't sent its hours yet. Open Orders of the Day (version 43 or later). "
                    + "Until then the fixed weekly times are used.";
        }
        boolean any = false;
        for (String id : Presets.ids()) {
            any |= st.find(id) != null;
        }
        if (!any) {
            text += "\nNone of the three schedules is in your list yet: add one under \"Ready-made from Orders\".";
        }
        if (st.strict) {
            text += "\nStrict mode: today's blocks can be added or get longer, never shorter. Shorter hours start the next "
                    + "day. Only a block that is your pick in Orders (the office morning, study or the gym) is not held.";
        }
        return text;
    }

    /** "today at 14:02", or with the date when it was another day. */
    private String sent(long at) {
        if (DateUtils.isToday(at)) {
            return "today at " + DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME);
        }
        return "on " + DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_ALL);
    }

    /** What is left of today for a schedule that follows Orders: "now - 10:00, 20:20 - 20:50". */
    private String todayLabel(List<OrdersLink.Span> spans) {
        String label = spansLabel(spans);
        return label.isEmpty() ? "nothing more" : label;
    }

    private String spansLabel(List<OrdersLink.Span> spans) {
        long now = Engine.wallNow();
        StringBuilder sb = new StringBuilder();
        if (spans != null) {
            for (OrdersLink.Span s : spans) {
                if (s.end <= now) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(s.start <= now ? "now" : Ui.when(this, s.start)).append(" - ").append(Ui.when(this, s.end));
            }
        }
        return sb.toString();
    }

    private View card(Schedule s, Engine.Active running, boolean strictLocked, Engine.Metered metered) {
        LinearLayout card = Ui.column(this, 14);
        card.setBackground(Ui.rounded(this, running != null ? Ui.CARD_RUNNING : Ui.CARD));

        LinearLayout top = Ui.row(this);
        TextView name = Ui.body(this, s.name);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(name, Ui.weight());
        Switch on = new Switch(this);
        on.setChecked(s.enabled);
        final String id = s.id;
        on.setOnCheckedChangeListener((button, checked) -> onEnabledSwitch(id, checked));
        top.addView(on);
        card.addView(top);

        Store st = Store.get(this);
        boolean followed = st.follow && s.enabled && Presets.isPreset(s.id);
        if (followed && OrdersSync.hasOrders(st, Engine.wallNow())) {
            // Its own weekly times are not in use: show the hours it runs on today.
            card.addView(Ui.small(this, "Today, from Orders: " + todayLabel(st.promised.get(s.id))));
            String pick = spansLabel(OrdersSync.softToday(st, s, Engine.now(), Engine.wallNow()));
            if (!pick.isEmpty()) {
                card.addView(Ui.small(this, "Your pick in Orders, not held: " + pick));
            }
        } else {
            int shown = 0;
            for (Window w : s.windows) {
                if (shown == 3) {
                    card.addView(Ui.small(this, "and " + (s.windows.size() - shown) + " more"));
                    break;
                }
                card.addView(Ui.small(this, w.label()));
                shown++;
            }
            if (s.windows.isEmpty()) {
                card.addView(Ui.small(this, "No times yet"));
            }
            if (followed) {
                card.addView(Ui.small(this, "Orders hasn't sent its hours: these fixed times are in use."));
            }
        }
        card.addView(Ui.small(this, appsLabel(s)));
        if (running != null) {
            TextView r = Ui.small(this, (s.limited() ? "Allowance used up: blocked until " : "Running until ")
                    + Ui.when(this, running.endsAt)
                    + (strictLocked ? " (locked)" : st.strict ? " (not held: your pick in Orders)" : ""));
            r.setTextColor(Ui.GREEN);
            card.addView(r);
        } else if (metered != null) {
            card.addView(Ui.small(this, ScheduleMath.left(metered.leftMs) + " left of "
                    + ScheduleMath.duration(s.limitMinutes) + ", until " + Ui.when(this, metered.endsAt)
                    + (metered.heldUntil <= 0 ? ""
                    : metered.heldUntil == metered.endsAt ? " (locked)"
                    : " (locked until " + Ui.when(this, metered.heldUntil) + ")")));
        }
        if (!s.enabled) {
            card.setAlpha(0.6f);
        }
        card.setOnClickListener(v -> openEditor(id));
        return card;
    }

    private static String appsLabel(Schedule s) {
        int n = s.apps.size();
        String apps = n == 1 ? "1 app" : n + " apps";
        String what = s.allowMode ? (n == 0 ? "the whole phone" : "the whole phone except " + apps) : apps;
        if (s.limited()) {
            return "Allows " + ScheduleMath.duration(s.limitMinutes) + " of " + what + " in each time, then blocks";
        }
        return "Blocks " + what;
    }

    /** Ready-made schedules from the Orders of the Day routine that are not in the list yet. */
    private void addPresets(LinearLayout root, Store st) {
        boolean header = false;
        for (String id : Presets.ids()) {
            if (st.find(id) != null) {
                continue;
            }
            if (!header) {
                root.addView(Ui.section(this, "Ready-made from Orders"));
                root.addView(Ui.small(this, "Built from your Orders of the Day routine. Add one, then tap it to change anything."
                        + (st.follow ? " Follow Orders is on: once added, it runs at the hours Orders sends, and the "
                        + "times shown here are only what it falls back on." : "")),
                        Ui.fullWidth(this, 0, 8));
                header = true;
            }
            LinearLayout card = Ui.column(this, 14);
            card.setBackground(Ui.rounded(this, Ui.CARD));
            LinearLayout top = Ui.row(this);
            TextView name = Ui.body(this, Presets.name(id));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            top.addView(name, Ui.weight());
            Button addIt = new Button(this);
            addIt.setText("Add");
            addIt.setOnClickListener(v -> addPreset(id));
            top.addView(addIt);
            card.addView(top);
            card.addView(Ui.small(this, Presets.summary(id)));
            for (Window w : Presets.windows(id)) {
                card.addView(Ui.small(this, w.label()));
            }
            root.addView(card, Ui.fullWidth(this, 0, 10));
        }
    }

    private void addPreset(String id) {
        Store st = Store.get(this);
        if (st.find(id) != null) {
            render();
            return;
        }
        Schedule s = Presets.build(this, id);
        ZonedDateTime now = Engine.now();
        long wallNow = Engine.wallNow();
        long end = Engine.firmEndOf(st, s, now, now.truncatedTo(ChronoUnit.MINUTES), wallNow);
        if (st.strict && end > wallNow) {
            new AlertDialog.Builder(this)
                    .setTitle("This starts now")
                    .setMessage("Strict mode is on, so \"" + s.name + "\" will be locked until " + Ui.when(this, end)
                            + ". You won't be able to change or delete it before then.")
                    .setPositiveButton("Start it", (dialog, which) -> commitPreset(s))
                    .setNegativeButton("Go back", null)
                    .show();
            return;
        }
        commitPreset(s);
    }

    private void commitPreset(Schedule s) {
        Store st = Store.get(this);
        if (st.find(s.id) != null) {
            render();
            return;
        }
        st.schedules.add(s);
        st.saveSchedules();
        WatchService.start(this);
        if (!s.allowMode && s.apps.isEmpty()) {
            Ui.toast(this, s.name + " added, but no social, video or game apps were found. Tap it to choose apps.");
        } else if (!s.allowMode) {
            Ui.toast(this, s.name + " added with " + s.apps.size() + " apps. Tap it to check the list.");
        } else {
            Ui.toast(this, s.name + " added.");
        }
        render();
    }

    private void onStrictSwitch(boolean on) {
        Store st = Store.get(this);
        if (on == st.strict) {
            return;
        }
        if (!on) {
            long held = Engine.look(this).heldUntil();
            if (held > 0) {
                Ui.toast(this, "Strict mode stays on until " + Ui.when(this, held) + ".");
                render();
                return;
            }
            st.strict = false;
            st.saveStrict();
            render();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Turn on strict mode?")
                .setMessage("While a schedule runs you won't be able to edit, turn off or delete it, "
                        + "turn strict mode off, or open Settings and the app installer (so Curfew can't be stopped "
                        + "or uninstalled). Calls, alarms and quick settings still work. Changing the phone's clock "
                        + "won't end a block early.")
                .setPositiveButton("Turn on", (dialog, which) -> {
                    st.strict = true;
                    st.saveStrict();
                    WatchService.start(this);
                    render();
                })
                .setNegativeButton("Cancel", (dialog, which) -> render())
                .setOnCancelListener(dialog -> render())
                .show();
    }

    private void onFollowSwitch(boolean on) {
        Store st = Store.get(this);
        if (on == st.follow) {
            return;
        }
        if (!on) {
            long end = 0;
            if (st.strict) {
                for (Engine.Active a : Engine.active(this)) {
                    if (Presets.isPreset(a.schedule.id)) {
                        end = Math.max(end, a.heldUntil);
                    }
                }
            }
            if (end > 0) {
                Ui.toast(this, "Follow Orders stays on until " + Ui.when(this, end)
                        + ": a schedule that follows it is running in strict mode.");
                render();
                return;
            }
            st.follow = false;
            st.saveFollow();
            WatchService.start(this);
            render();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Follow Orders?")
                .setMessage("Study, Screens off and Work will run at the hours the Orders of the Day app plans for "
                        + "each day, instead of their fixed weekly times. If Orders says one of them is running "
                        + "now, it starts right away." + (st.strict
                        ? " Strict mode is on: it will be locked until it ends, and today's blocks can be added "
                        + "or get longer, never shorter."
                        : ""))
                .setPositiveButton("Turn on", (dialog, which) -> {
                    st.follow = true;
                    st.saveFollow();
                    OrdersSync.changed();
                    WatchService.start(this);
                    render();
                })
                .setNegativeButton("Cancel", (dialog, which) -> render())
                .setOnCancelListener(dialog -> render())
                .show();
    }

    private void onEnabledSwitch(String id, boolean checked) {
        Store st = Store.get(this);
        Schedule s = st.find(id);
        if (s == null || s.enabled == checked) {
            return;
        }
        if (!checked && Engine.isLocked(this, id)) {
            Ui.toast(this, "This schedule is running in strict mode. You can turn it off after it ends.");
            render();
            return;
        }
        s.enabled = checked;
        st.saveSchedules();
        WatchService.start(this);
        render();
    }

    private void openEditor(String id) {
        long held = Engine.look(this).heldUntil(id);
        if (held > 0) {
            Ui.toast(this, "Locked by strict mode until " + Ui.when(this, held) + ".");
            return;
        }
        startActivity(new Intent(this, ScheduleActivity.class).putExtra(ScheduleActivity.EXTRA_ID, id));
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (Exception e) {
            Ui.toast(this, "This phone could not open that screen.");
        }
    }
}
