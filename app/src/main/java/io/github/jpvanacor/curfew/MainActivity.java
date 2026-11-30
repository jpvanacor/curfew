package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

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

        root.addView(Ui.small(this, "Calls, the home screen, the keyboard and alarms are never blocked."),
                Ui.fullWidth(this, 16, 0));

        setContentView(scroll);
        final ScrollView current = scroll;
        current.post(() -> current.scrollTo(0, keepScroll));
    }

    private void addStatus(LinearLayout root) {
        boolean enabled = serviceEnabled();
        boolean running = BlockerService.isRunning();
        if (running) {
            TextView on = Ui.body(this, "Blocking is on");
            on.setTextColor(Ui.GREEN);
            root.addView(on);
            return;
        }
        TextView off = Ui.body(this, enabled ? "Blocking is starting" : "Blocking is off");
        off.setTextColor(Ui.RED);
        root.addView(off);
        root.addView(Ui.small(this, enabled
                ? "If this does not change in a few seconds, turn Curfew off and on again in Accessibility."
                : "Turn on Curfew in Accessibility settings (under Downloaded apps or Installed apps)."));
        Button accessibility = new Button(this);
        accessibility.setText("Open Accessibility settings");
        accessibility.setOnClickListener(v -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(accessibility, Ui.fullWidth(this, 6, 0));
        root.addView(Ui.small(this, "If the switch is greyed out or says \"Restricted setting\": open App info, "
                + "tap ⋮ at the top right, choose \"Allow restricted settings\", then turn Curfew on again."),
                Ui.fullWidth(this, 10, 0));
        Button info = new Button(this);
        info.setText("Open App info");
        info.setOnClickListener(v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        root.addView(info, Ui.fullWidth(this, 6, 0));
    }

    private String strictHelp(boolean strict, boolean locked, long lockEnd) {
        if (!strict) {
            return "Off: you can edit or turn off any schedule at any time.\n"
                    + "On: while a schedule runs, you can't edit, turn off or delete it, turn strict mode off, "
                    + "or open Curfew's pages in Settings. Changing the phone's clock won't end a block early.";
        }
        if (locked) {
            return "Locked until " + Ui.when(this, lockEnd) + ". Running schedules, this switch and "
                    + "Curfew's pages in Settings unlock when the block ends.";
        }
        return "On: each schedule locks while it runs.";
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

        card.addView(Ui.small(this, timeLabel(s) + "  ·  " + ScheduleMath.daysLabel(s.days)));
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

    private static String timeLabel(Schedule s) {
        String label = ScheduleMath.hhmm(s.start) + " - " + ScheduleMath.hhmm(s.end);
        if (s.end == s.start) {
            return label + " (24 h)";
        }
        return s.end < s.start ? label + " (next day)" : label;
    }

    private static String appsLabel(Schedule s) {
        int n = s.apps.size();
        String apps = n == 1 ? "1 app" : n + " apps";
        if (s.allowMode) {
            return n == 0 ? "Blocks the whole phone" : "Blocks the whole phone except " + apps;
        }
        return "Blocks " + apps;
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
                        + "turn strict mode off, or open Curfew's pages in Settings (App info, Accessibility, "
                        + "uninstall). Changing the phone's clock won't end a block early.")
                .setPositiveButton("Turn on", (dialog, which) -> {
                    st.strict = true;
                    st.saveStrict();
                    BlockerService.poke();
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
        BlockerService.poke();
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

    private boolean serviceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null) {
            return false;
        }
        ComponentName me = new ComponentName(this, BlockerService.class);
        for (String item : list.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(item))) {
                return true;
            }
        }
        return false;
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (Exception e) {
            Ui.toast(this, "This phone could not open that screen.");
        }
    }
}
