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
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Status, strict mode and the list of schedules. */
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
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresh);
    }

    private void render() {
        final int keepScroll = scroll != null ? scroll.getScrollY() : 0;
        Store st = Store.get(this);
        List<Engine.Active> active = Engine.active(this);
        boolean locked = st.strict && !active.isEmpty();
        long lockEnd = Engine.latestEnd(active);

        scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this, 20);
        scroll.addView(root);

        root.addView(Ui.title(this, getString(R.string.app_name)));
        addStatus(root);

        if (!active.isEmpty()) {
            root.addView(Ui.section(this, "Running now"));
            for (Engine.Active a : active) {
                TextView t = Ui.body(this, a.schedule.name + " until " + Ui.when(this, a.endsAt));
                t.setTextColor(Ui.GREEN);
                root.addView(t);
            }
        }

        root.addView(Ui.section(this, "Strict mode"));
        Switch strict = new Switch(this);
        strict.setText(st.strict ? (locked ? "On, locked" : "On") : "Off");
        strict.setChecked(st.strict);
        strict.setOnCheckedChangeListener((button, on) -> onStrictSwitch(on));
        root.addView(strict, Ui.fullWidth(this, 0, 4));
        root.addView(Ui.small(this, strictHelp(st.strict, locked, lockEnd)));

        root.addView(Ui.section(this, "Schedules"));
        if (st.schedules.isEmpty()) {
            root.addView(Ui.small(this, "No schedules yet. Add one below."));
        }
        for (Schedule s : st.schedules) {
            root.addView(card(s, Engine.find(active, s.id), locked), Ui.fullWidth(this, 0, 10));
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

    private String strictHelp(boolean strict, boolean locked, long lockEnd) {
        if (!strict) {
            return "Off: you can edit or turn off any schedule at any time.\n"
                    + "On: while a schedule runs, you can't edit, turn off or delete it, turn strict mode off, "
                    + "or open Settings and the app installer. Changing the phone's clock won't end a block early.";
        }
        if (locked) {
            return "Locked until " + Ui.when(this, lockEnd) + ". Running schedules, this switch, Settings and "
                    + "the app installer unlock when the block ends.";
        }
        return "On: each schedule locks while it runs, and so do Settings and the app installer.";
    }

    private View card(Schedule s, Engine.Active running, boolean strictLocked) {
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
        card.addView(Ui.small(this, appsLabel(s)));
        if (running != null) {
            TextView r = Ui.small(this, "Running until " + Ui.when(this, running.endsAt)
                    + (strictLocked ? " (locked)" : ""));
            r.setTextColor(Ui.GREEN);
            card.addView(r);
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
        if (s.allowMode) {
            return n == 0 ? "Blocks the whole phone" : "Blocks the whole phone except " + apps;
        }
        return "Blocks " + apps;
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
                root.addView(Ui.small(this, "Built from your Orders of the Day routine. Add one, then tap it to change anything."),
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
        int rem = s.remainingMinutes(ZonedDateTime.now());
        if (st.strict && rem >= 0) {
            long end = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES).plusMinutes(rem).toInstant().toEpochMilli();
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
            List<Engine.Active> active = Engine.active(this);
            if (!active.isEmpty()) {
                Ui.toast(this, "Strict mode stays on until " + Ui.when(this, Engine.latestEnd(active)) + ".");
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
        if (Engine.isLocked(this, id)) {
            Engine.Active a = Engine.find(Engine.active(this), id);
            Ui.toast(this, "Locked by strict mode until " + (a != null ? Ui.when(this, a.endsAt) : "the block ends") + ".");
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
