package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The timed apps: the switch, the most minutes each time, the block afterwards and the list (Timed has the rules). */
public class TimedActivity extends Activity {
    private boolean wantOn;
    private final Set<String> apps = new TreeSet<>();
    /** The list on the screen is the one Curfew proposed, and was not saved yet. */
    private boolean proposed;

    private Switch onSwitch;
    private EditText limitEdit;
    private EditText blockEdit;
    private TextView limitHint;
    private TextView blockHint;
    private Button appsButton;
    private TextView appsSummary;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // The look lets whatever was waiting for its day count first.
        Engine.look(this);
        Timed.Rules r = Store.get(this).timed;
        String limit = String.valueOf(r.wantedLimit());
        String block = String.valueOf(r.wantedBlock());
        if (saved != null && saved.getStringArrayList("apps") != null) {
            wantOn = saved.getBoolean("on");
            apps.addAll(saved.getStringArrayList("apps"));
            proposed = saved.getBoolean("proposed");
            limit = saved.getString("limit", limit);
            block = saved.getString("block", block);
        } else {
            wantOn = r.wantedOn();
            apps.addAll(r.wantedApps());
            if (!r.on && r.apps.isEmpty()) {
                // Nothing set up yet: start from the games, social and video apps found on the phone.
                apps.addAll(Presets.distractingApps(this));
                proposed = !apps.isEmpty();
            }
        }
        build(limit, block);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (limitEdit == null) {
            return;
        }
        out.putBoolean("on", onSwitch.isChecked());
        out.putStringArrayList("apps", new ArrayList<>(apps));
        out.putBoolean("proposed", proposed);
        out.putString("limit", limitEdit.getText().toString());
        out.putString("block", blockEdit.getText().toString());
    }

    private void build(String limit, String block) {
        Store st = Store.get(this);
        Timed.Rules r = st.timed;
        Timed.Stamp now = Engine.stamp(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this, 20);
        scroll.addView(root);

        root.addView(Ui.title(this, "Timed apps"));
        root.addView(Ui.small(this, "Each time you open an app on this list, it asks how long. The time you pick runs "
                + "on the clock for all the apps on the list together, whether you stay in the app or not. When it is "
                + "over, all of them are blocked for a while. After that, the next one you open asks again."));

        onSwitch = new Switch(this);
        onSwitch.setChecked(wantOn);
        onSwitch.setText(wantOn ? "On" : "Off");
        onSwitch.setOnCheckedChangeListener((button, checked) -> {
            wantOn = checked;
            onSwitch.setText(checked ? "On" : "Off");
        });
        root.addView(onSwitch, Ui.fullWidth(this, 14, 4));
        if (r.on && r.offAsked != null) {
            root.addView(Ui.small(this, "Switching off was asked for: it is on until " + due(this, r.offAsked, now)
                    + ". Turn the switch on and save to keep it on."));
        }

        root.addView(Ui.section(this, "Most minutes each time"));
        limitEdit = minutesField(limit);
        root.addView(fieldRow(limitEdit), Ui.fullWidth(this, 0, 0));
        limitHint = Ui.small(this, "");
        root.addView(limitHint);
        if (r.on && r.limitNext > 0) {
            root.addView(Ui.small(this, "Now " + ScheduleMath.duration(r.limit) + ". "
                    + ScheduleMath.duration(r.limitNext) + " counts from " + due(this, r.limitAsked, now) + "."));
        }

        root.addView(Ui.section(this, "Blocked afterwards for"));
        blockEdit = minutesField(block);
        root.addView(fieldRow(blockEdit), Ui.fullWidth(this, 0, 0));
        blockHint = Ui.small(this, "");
        root.addView(blockHint);
        if (r.on && r.blockNext > 0) {
            root.addView(Ui.small(this, "Now " + ScheduleMath.duration(r.block) + ". "
                    + ScheduleMath.duration(r.blockNext) + " counts from " + due(this, r.blockAsked, now) + "."));
        }

        root.addView(Ui.section(this, "Apps"));
        appsButton = new Button(this);
        appsButton.setAllCaps(false);
        appsButton.setOnClickListener(v -> AppPicker.show(this, "Apps that ask how long", apps, chosen -> {
            apps.clear();
            apps.addAll(chosen);
            proposed = false;
            updateApps();
        }));
        root.addView(appsButton, Ui.fullWidth(this, 0, 0));
        appsSummary = Ui.small(this, "");
        root.addView(appsSummary);
        if (r.on) {
            for (Map.Entry<String, Timed.App> e : r.apps.entrySet()) {
                if (e.getValue().leaving != null) {
                    root.addView(Ui.small(this, AppPicker.labels(this, java.util.Collections.singleton(e.getKey()))
                            + " leaves the list on " + due(this, e.getValue().leaving, now) + ". Tick it again to keep it."));
                }
            }
        }

        root.addView(Ui.small(this, "Making it easier takes a day: an app off the list, more minutes, a shorter "
                + "block and switching this off each start to count 24 hours after you save them. Anything "
                + "stricter counts at once. A slip can be taken back for 10 minutes: an app just added, or the "
                + "switch just turned on. Calls, the home screen, the keyboard and alarms are never timed."),
                Ui.fullWidth(this, 22, 0));

        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(v -> save());
        root.addView(save, Ui.fullWidth(this, 18, 0));

        setContentView(scroll);
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateHints();
            }
        };
        limitEdit.addTextChangedListener(watcher);
        blockEdit.addTextChangedListener(watcher);
        updateHints();
        updateApps();
    }

    private EditText minutesField(String text) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        e.setEms(4);
        e.setText(text);
        return e;
    }

    private LinearLayout fieldRow(EditText field) {
        LinearLayout row = Ui.row(this);
        row.addView(field);
        row.addView(Ui.body(this, "  minutes"), Ui.weight());
        return row;
    }

    /** The number typed in a field, or 0 when it is empty or holds no number. */
    private static int typed(EditText field) {
        try {
            return Math.max(0, Integer.parseInt(field.getText().toString().trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void updateHints() {
        int limit = typed(limitEdit);
        if (limit <= 0) {
            limitHint.setText("Type a number from 1 to " + Timed.MAX_LIMIT + ".");
        } else {
            StringBuilder sb = new StringBuilder("The question will offer: ");
            int[] choices = Timed.choices(Timed.clampLimit(limit));
            for (int i = 0; i < choices.length; i++) {
                sb.append(i > 0 ? ", " : "").append(ScheduleMath.duration(choices[i]));
            }
            limitHint.setText(sb.append(".").append(limit > Timed.MAX_LIMIT
                    ? " " + ScheduleMath.duration(Timed.MAX_LIMIT) + " is the most." : ""));
        }
        int block = typed(blockEdit);
        if (block <= 0) {
            blockHint.setText("Type a number from " + Timed.MIN_BLOCK + " to " + Timed.MAX_BLOCK + ".");
        } else {
            blockHint.setText("That is " + ScheduleMath.duration(Timed.clampBlock(block)) + "."
                    + (block < Timed.MIN_BLOCK ? " " + Timed.MIN_BLOCK + " minutes is the least."
                    : block > Timed.MAX_BLOCK ? " 24 hours is the most." : ""));
        }
    }

    private void updateApps() {
        appsButton.setText("Apps that ask (" + apps.size() + ")");
        if (apps.isEmpty()) {
            appsSummary.setText("No apps chosen yet.");
            return;
        }
        appsSummary.setText((proposed ? "Curfew ticked the games, social and video apps it recognised. Check the list "
                + "before you save: " : "") + AppPicker.labels(this, apps));
    }

    private void save() {
        final int limit = typed(limitEdit);
        final int block = typed(blockEdit);
        if (limit <= 0) {
            Ui.toast(this, "Type the most minutes for one time.");
            return;
        }
        if (block <= 0) {
            Ui.toast(this, "Type how many minutes the apps are blocked afterwards.");
            return;
        }
        final boolean on = onSwitch.isChecked();
        if (on && apps.isEmpty()) {
            Ui.toast(this, "Choose at least one app.");
            return;
        }
        Timed.Rules r = Store.get(this).timed;
        Engine.look(this);
        if (!Timed.binds(r, on, limit, block)) {
            commit(on, limit, block);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Save these rules?")
                .setMessage(count(apps.size()) + ": up to " + ScheduleMath.duration(Timed.clampLimit(limit))
                        + " each time, then blocked for " + ScheduleMath.duration(Timed.clampBlock(block)) + ".\n\n"
                        + "From now on an easier rule (an app off the list, more minutes, a shorter block, switching "
                        + "this off) only starts to count 24 hours after you save it.")
                .setPositiveButton("Save", (dialog, which) -> commit(on, limit, block))
                .setNegativeButton("Go back", null)
                .show();
    }

    private void commit(boolean on, int limit, int block) {
        Store st = Store.get(this);
        Timed.Stamp now = Engine.stamp(this);
        Timed.change(st.timed, on, limit, block, apps, now);
        st.saveTimed();
        WatchService.start(this);
        List<String> waiting = waiting(this, st.timed, now);
        if (!waiting.isEmpty()) {
            Ui.toast(this, "Saved. " + String.join(" ", waiting));
        }
        finish();
    }

    static String count(int n) {
        return n == 1 ? "1 app" : n + " apps";
    }

    /** When something asked for at that moment starts to count: "09:26", or with the weekday when it is another day. */
    private static String due(Context c, Timed.Stamp asked, Timed.Stamp now) {
        return Ui.when(c, now.wall + (asked == null ? 0 : Timed.waitLeft(asked, now)));
    }

    /** The easier rules that are waiting for their day to pass, one line each. Empty when nothing waits. */
    static List<String> waiting(Context c, Timed.Rules r, Timed.Stamp now) {
        List<String> out = new ArrayList<>();
        if (!r.on) {
            return out;
        }
        if (r.offAsked != null) {
            out.add("Switches off on " + due(c, r.offAsked, now) + ".");
        }
        if (r.limitNext > 0) {
            out.add("Up to " + ScheduleMath.duration(r.limitNext) + " from " + due(c, r.limitAsked, now) + ".");
        }
        if (r.blockNext > 0) {
            out.add("Blocked for " + ScheduleMath.duration(r.blockNext) + " from " + due(c, r.blockAsked, now) + ".");
        }
        int leaving = 0;
        long last = 0;
        for (Timed.App a : r.apps.values()) {
            if (a.leaving != null) {
                leaving++;
                last = Math.max(last, Timed.waitLeft(a.leaving, now));
            }
        }
        if (leaving > 0) {
            out.add(count(leaving) + (leaving == 1 ? " leaves" : " leave") + " the list by "
                    + Ui.when(c, now.wall + last) + ".");
        }
        return out;
    }
}
