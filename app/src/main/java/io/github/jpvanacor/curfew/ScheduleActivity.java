package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ToggleButton;

import org.json.JSONObject;

import java.text.Collator;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

/** Create or edit one schedule. */
public class ScheduleActivity extends Activity {
    public static final String EXTRA_ID = "id";

    private Schedule draft;
    private boolean isNew;

    private EditText nameEdit;
    private LinearLayout timesBox;
    private RadioButton allowOnly;
    private TextView modeHint;
    private Button appsButton;
    private TextView appsSummary;
    /** Null for a ready-made schedule: those have no allowance. */
    private EditText limitEdit;
    private TextView limitHint;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Store st = Store.get(this);
        if (saved != null && saved.getString("draft") != null) {
            try {
                draft = Schedule.fromJson(new JSONObject(saved.getString("draft")));
                isNew = saved.getBoolean("isNew");
            } catch (Exception e) {
                draft = null;
            }
        }
        if (draft == null) {
            String id = getIntent().getStringExtra(EXTRA_ID);
            Schedule existing = st.find(id);
            isNew = existing == null;
            draft = isNew ? Schedule.newDefault(st.schedules.size() + 1) : existing.copy();
        }
        if (!isNew && Engine.isLocked(this, draft.id)) {
            Ui.toast(this, "This schedule is running in strict mode. You can edit it after it ends.");
            finish();
            return;
        }
        build();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (draft == null || nameEdit == null) {
            return;
        }
        readForm();
        try {
            out.putString("draft", draft.toJson().toString());
            out.putBoolean("isNew", isNew);
        } catch (Exception ignored) {
            // Edits on screen are lost only if the screen is rebuilt.
        }
    }

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this, 20);
        scroll.addView(root);

        root.addView(Ui.title(this, isNew ? "New schedule" : "Edit schedule"));

        root.addView(Ui.section(this, "Name"));
        nameEdit = new EditText(this);
        nameEdit.setSingleLine(true);
        nameEdit.setText(draft.name);
        root.addView(nameEdit, Ui.fullWidth(this, 0, 0));

        root.addView(Ui.section(this, "When"));
        if (!isNew && Store.get(this).follow && Presets.isPreset(draft.id)) {
            root.addView(Ui.small(this, "Follow Orders is on: this schedule runs at the hours the Orders of the Day app "
                    + "sends, not at the times below. These are used only while Orders hasn't sent its hours."),
                    Ui.fullWidth(this, 0, 6));
        }
        root.addView(Ui.small(this, "Each time has its own days. Tap one to change it."), Ui.fullWidth(this, 0, 6));
        timesBox = Ui.column(this, 0);
        root.addView(timesBox, Ui.fullWidth(this, 0, 0));
        Button addTime = new Button(this);
        addTime.setText("Add a time");
        addTime.setAllCaps(false);
        addTime.setOnClickListener(v -> editWindow(-1));
        root.addView(addTime, Ui.fullWidth(this, 2, 0));

        root.addView(Ui.section(this, "What to block"));
        RadioGroup mode = new RadioGroup(this);
        RadioButton blockOnly = new RadioButton(this);
        blockOnly.setId(View.generateViewId());
        blockOnly.setText("Only the apps I choose");
        allowOnly = new RadioButton(this);
        allowOnly.setId(View.generateViewId());
        allowOnly.setText("The whole phone, except the apps I choose");
        mode.addView(blockOnly);
        mode.addView(allowOnly);
        mode.check(draft.allowMode ? allowOnly.getId() : blockOnly.getId());
        mode.setOnCheckedChangeListener((group, checkedId) -> {
            draft.allowMode = checkedId == allowOnly.getId();
            updateApps();
        });
        root.addView(mode);
        modeHint = Ui.small(this, "");
        root.addView(modeHint);

        appsButton = new Button(this);
        appsButton.setAllCaps(false);
        appsButton.setOnClickListener(v -> pickApps());
        root.addView(appsButton, Ui.fullWidth(this, 10, 0));
        appsSummary = Ui.small(this, "");
        root.addView(appsSummary);

        root.addView(Ui.section(this, "Allowance"));
        if (Presets.isPreset(draft.id)) {
            root.addView(Ui.small(this, "The ready-made schedules block for the whole of their times. For an allowance, "
                    + "add a schedule of your own."));
        } else {
            LinearLayout row = Ui.row(this);
            limitEdit = new EditText(this);
            limitEdit.setSingleLine(true);
            limitEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
            limitEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
            limitEdit.setEms(4);
            limitEdit.setHint("0");
            limitEdit.setText(draft.limitMinutes > 0 ? String.valueOf(draft.limitMinutes) : "");
            row.addView(limitEdit);
            row.addView(Ui.body(this, "  minutes in each time"), Ui.weight());
            root.addView(row, Ui.fullWidth(this, 0, 0));
            limitHint = Ui.small(this, "");
            root.addView(limitHint);
            limitEdit.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    updateLimit();
                }
            });
        }

        Button save = new Button(this);
        save.setText(isNew ? "Create schedule" : "Save");
        save.setOnClickListener(v -> save());
        root.addView(save, Ui.fullWidth(this, 28, 0));

        if (!isNew) {
            Button delete = new Button(this);
            delete.setText("Delete schedule");
            delete.setTextColor(Ui.RED);
            delete.setOnClickListener(v -> confirmDelete());
            root.addView(delete, Ui.fullWidth(this, 10, 0));
        }

        setContentView(scroll);
        renderTimes();
        updateApps();
    }

    /** The allowance typed in the form: 0 when the field is empty, is not there, or holds no number. */
    private int typedLimit() {
        if (limitEdit == null) {
            return 0;
        }
        try {
            int n = Integer.parseInt(limitEdit.getText().toString().trim());
            return Math.max(0, Math.min(ScheduleMath.MINUTES_PER_DAY - 1, n));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void updateLimit() {
        if (limitHint == null) {
            return;
        }
        int n = typedLimit();
        if (n == 0) {
            limitHint.setText("0 or empty: no allowance, blocked for the whole of each time.\n"
                    + "With a number, the apps can be used that many minutes in each time, all of them together, and "
                    + "are blocked from then until that time ends.");
            return;
        }
        StringBuilder sb = new StringBuilder("In each time the apps can be used for " + ScheduleMath.duration(n)
                + ", all of them together. Then they are blocked until that time ends. Every time starts with the full "
                + ScheduleMath.duration(n) + ": nothing is carried over. Outside the times the apps are free.");
        for (Window w : draft.windows) {
            if (ScheduleMath.durationMinutes(w.start, w.end) <= n) {
                sb.append("\nNote: ").append(w.timeLabel()).append(" is not longer than the allowance, so nothing is "
                        + "ever blocked in it.");
                break;
            }
        }
        limitHint.setText(sb);
    }

    private void renderTimes() {
        timesBox.removeAllViews();
        if (draft.windows.isEmpty()) {
            timesBox.addView(Ui.small(this, "No times yet. Add one below."));
        }
        for (int i = 0; i < draft.windows.size(); i++) {
            final int index = i;
            Window w = draft.windows.get(i);
            LinearLayout row = Ui.row(this);
            int pad = Ui.dp(this, 12);
            row.setPadding(pad, Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
            row.setBackground(Ui.rounded(this, Ui.CARD));
            LinearLayout text = Ui.column(this, 0);
            text.addView(Ui.body(this, ScheduleMath.daysLabel(w.days)));
            text.addView(Ui.small(this, w.timeLabel()));
            row.addView(text, Ui.weight());
            Button remove = new Button(this);
            remove.setText("Remove");
            remove.setAllCaps(false);
            remove.setOnClickListener(v -> {
                draft.windows.remove(index);
                renderTimes();
            });
            row.addView(remove);
            row.setOnClickListener(v -> editWindow(index));
            timesBox.addView(row, Ui.fullWidth(this, 0, 8));
        }
        updateLimit();
    }

    /** Add a time (index -1) or change one. */
    private void editWindow(int index) {
        final Window w = index >= 0 ? draft.windows.get(index).copy() : new Window(ScheduleMath.WEEKDAYS, 8 * 60, 12 * 60);
        LinearLayout box = Ui.column(this, 16);

        box.addView(Ui.small(this, "Days it starts"));
        LinearLayout daysRow = Ui.row(this);
        final ToggleButton[] toggles = new ToggleButton[7];
        for (int i = 0; i < 7; i++) {
            ToggleButton t = new ToggleButton(this);
            String label = ScheduleMath.dayShort(i).substring(0, 2);
            t.setTextOn(label);
            t.setTextOff(label);
            t.setChecked((w.days & (1 << i)) != 0);
            t.setText(label);
            t.setTextSize(12);
            t.setAllCaps(false);
            t.setMinWidth(0);
            t.setMinimumWidth(0);
            t.setPadding(0, t.getPaddingTop(), 0, t.getPaddingBottom());
            daysRow.addView(t, Ui.weight());
            toggles[i] = t;
        }
        box.addView(daysRow, Ui.fullWidth(this, 0, 0));

        LinearLayout quick = Ui.row(this);
        quick.addView(daysButton("Every day", ScheduleMath.ALL_DAYS, toggles), Ui.weight());
        quick.addView(daysButton("Weekdays", ScheduleMath.WEEKDAYS, toggles), Ui.weight());
        quick.addView(daysButton("Weekend", ScheduleMath.WEEKEND, toggles), Ui.weight());
        box.addView(quick, Ui.fullWidth(this, 0, 8));

        LinearLayout times = Ui.row(this);
        final Button startButton = new Button(this);
        startButton.setAllCaps(false);
        final Button endButton = new Button(this);
        endButton.setAllCaps(false);
        times.addView(startButton, Ui.weight());
        times.addView(endButton, Ui.weight());
        box.addView(times, Ui.fullWidth(this, 0, 0));
        final TextView hint = Ui.small(this, "");
        box.addView(hint);

        final Runnable refresh = () -> {
            startButton.setText("Start  " + ScheduleMath.hhmm(w.start));
            endButton.setText("End  " + ScheduleMath.hhmm(w.end));
            hint.setText(timeHint(w));
        };
        startButton.setOnClickListener(v -> pickTime(w.start, m -> {
            w.start = m;
            refresh.run();
        }));
        endButton.setOnClickListener(v -> pickTime(w.end, m -> {
            w.end = m;
            refresh.run();
        }));
        refresh.run();

        new AlertDialog.Builder(this)
                .setTitle(index >= 0 ? "Change this time" : "Add a time")
                .setView(box)
                .setPositiveButton("OK", (dialog, which) -> {
                    int days = 0;
                    for (int i = 0; i < 7; i++) {
                        if (toggles[i].isChecked()) {
                            days |= 1 << i;
                        }
                    }
                    if (days == 0) {
                        Ui.toast(this, "Pick at least one day. Nothing was changed.");
                        return;
                    }
                    w.days = days;
                    if (index >= 0) {
                        draft.windows.set(index, w);
                    } else {
                        draft.windows.add(w);
                    }
                    renderTimes();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private Button daysButton(String label, int mask, ToggleButton[] toggles) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setOnClickListener(v -> {
            for (int i = 0; i < 7; i++) {
                toggles[i].setChecked((mask & (1 << i)) != 0);
            }
        });
        return b;
    }

    private void pickTime(int current, IntConsumer onPicked) {
        new TimePickerDialog(this, (picker, hour, minute) -> onPicked.accept(hour * 60 + minute),
                current / 60, current % 60, DateFormat.is24HourFormat(this)).show();
    }

    private static String timeHint(Window w) {
        String length = ScheduleMath.duration(ScheduleMath.durationMinutes(w.start, w.end));
        if (w.end == w.start) {
            return "Lasts 24 hours, until " + ScheduleMath.hhmm(w.end) + " the next day.";
        }
        if (w.end < w.start) {
            return "Ends the next day at " + ScheduleMath.hhmm(w.end) + " (" + length + ").";
        }
        return "Lasts " + length + ".";
    }

    private void updateApps() {
        int n = draft.apps.size();
        if (draft.allowMode) {
            appsButton.setText("Apps to allow (" + n + ")");
            modeHint.setText("Every other app is blocked. Calls, the home screen, the keyboard and alarms always work.");
            appsSummary.setText(n == 0 ? "None: only calls, the home screen, the keyboard and alarms work." : labels(draft.apps));
        } else {
            appsButton.setText("Apps to block (" + n + ")");
            modeHint.setText("Only these apps are blocked.");
            appsSummary.setText(n == 0 ? "No apps chosen yet." : labels(draft.apps));
        }
    }

    private String labels(Set<String> packages) {
        PackageManager pm = getPackageManager();
        List<String> names = new ArrayList<>();
        for (String p : packages) {
            try {
                names.add(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString());
            } catch (Exception e) {
                // Not installed on this phone: nothing to show.
            }
        }
        if (names.isEmpty()) {
            return "None of these apps is installed.";
        }
        names.sort(Collator.getInstance());
        int shown = Math.min(names.size(), 8);
        StringBuilder sb = new StringBuilder(String.join(", ", names.subList(0, shown)));
        if (names.size() > shown) {
            sb.append(" and ").append(names.size() - shown).append(" more");
        }
        return sb.toString();
    }

    private void pickApps() {
        final Set<String> chosen = new HashSet<>(draft.apps);
        LinearLayout box = Ui.column(this, 12);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search apps");
        box.addView(search, Ui.fullWidth(this, 0, 4));
        TextView loading = Ui.small(this, "Loading apps…");
        box.addView(loading);
        ListView list = new ListView(this);
        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        box.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height));
        final AppAdapter adapter = new AppAdapter(chosen);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, rowId) -> {
            AppEntry e = adapter.getItem(position);
            if (!chosen.remove(e.pkg)) {
                chosen.add(e.pkg);
            }
            adapter.notifyDataSetChanged();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.filter(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        new AlertDialog.Builder(this)
                .setTitle(draft.allowMode ? "Apps allowed during the block" : "Apps to block")
                .setView(box)
                .setPositiveButton("OK", (dialog, which) -> {
                    draft.apps.clear();
                    draft.apps.addAll(chosen);
                    updateApps();
                })
                .setNegativeButton("Cancel", null)
                .show();
        final Set<String> firstChosen = new HashSet<>(chosen);
        new Thread(() -> {
            List<AppEntry> apps = loadApps(firstChosen);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                adapter.setAll(apps);
            });
        }).start();
    }

    /** Apps with an icon on the home screen, chosen ones first, then by name. */
    private List<AppEntry> loadApps(Set<String> chosen) {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, AppEntry> byPackage = new HashMap<>();
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            if (r.activityInfo == null) {
                continue;
            }
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || byPackage.containsKey(pkg)) {
                continue;
            }
            CharSequence label = r.activityInfo.applicationInfo.loadLabel(pm);
            byPackage.put(pkg, new AppEntry(pkg, label == null ? pkg : label.toString()));
        }
        List<AppEntry> apps = new ArrayList<>(byPackage.values());
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> {
            boolean ca = chosen.contains(a.pkg);
            boolean cb = chosen.contains(b.pkg);
            if (ca != cb) {
                return ca ? -1 : 1;
            }
            return collator.compare(a.label, b.label);
        });
        return apps;
    }

    private void save() {
        readForm();
        if (draft.windows.isEmpty()) {
            Ui.toast(this, "Add at least one time.");
            return;
        }
        if (!draft.allowMode && draft.apps.isEmpty()) {
            Ui.toast(this, "Choose at least one app to block.");
            return;
        }
        if (!isNew && Engine.isLocked(this, draft.id)) {
            Ui.toast(this, "This schedule is running in strict mode. You can edit it after it ends.");
            return;
        }
        if (ScheduleMath.coversWeek(draft.windows)) {
            new AlertDialog.Builder(this)
                    .setTitle("These times cover the whole week")
                    .setMessage("They leave no gap, so this schedule would always be running. With strict mode on it "
                            + "could never be changed or deleted again, and strict mode could never be turned off.")
                    .setPositiveButton("Save anyway", (dialog, which) -> confirmStart())
                    .setNegativeButton("Go back", null)
                    .show();
            return;
        }
        confirmStart();
    }

    /** Saves, after a warning when strict mode would hold the schedule right away. */
    private void confirmStart() {
        // Would it be running now? By its own times, or by Orders' hours when it follows them.
        Store st = Store.get(this);
        ZonedDateTime now = Engine.now();
        long wallNow = Engine.wallNow();
        long end = draft.enabled ? Engine.lockEndOf(st, draft, now, now.truncatedTo(ChronoUnit.MINUTES), wallNow) : -1;
        if (st.strict && end > wallNow) {
            new AlertDialog.Builder(this)
                    .setTitle("This starts now")
                    .setMessage((draft.limited()
                            ? "Strict mode is on and one of this schedule's times is running, so it will be locked until "
                            : "Strict mode is on, so this schedule will be locked until ") + Ui.when(this, end)
                            + ". You won't be able to change or delete it before then.")
                    .setPositiveButton("Start it", (dialog, which) -> commit())
                    .setNegativeButton("Go back", null)
                    .show();
            return;
        }
        commit();
    }

    private void commit() {
        Store st = Store.get(this);
        Schedule current = st.find(draft.id);
        if (current == null) {
            st.schedules.add(draft);
        } else {
            st.schedules.set(st.schedules.indexOf(current), draft);
        }
        st.saveSchedules();
        WatchService.start(this);
        finish();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + draft.name + "\"?")
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (Engine.isLocked(this, draft.id)) {
                        Ui.toast(this, "This schedule is running in strict mode. You can delete it after it ends.");
                        return;
                    }
                    Store st = Store.get(this);
                    Schedule current = st.find(draft.id);
                    if (current != null) {
                        st.schedules.remove(current);
                        st.saveSchedules();
                    }
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void readForm() {
        String name = nameEdit.getText().toString().trim();
        draft.name = name.isEmpty() ? "Block" : name;
        draft.allowMode = allowOnly.isChecked();
        if (limitEdit != null) {
            draft.limitMinutes = typedLimit();
        }
    }

    private static final class AppEntry {
        final String pkg;
        final String label;

        AppEntry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    private static final class Row {
        final LinearLayout view;
        final ImageView icon;
        final TextView label;
        final CheckBox check;

        Row(Context c) {
            view = Ui.row(c);
            int pad = Ui.dp(c, 6);
            view.setPadding(pad, pad, pad, pad);
            icon = new ImageView(c);
            int size = Ui.dp(c, 36);
            view.addView(icon, new LinearLayout.LayoutParams(size, size));
            label = Ui.body(c, "");
            label.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 8), 0);
            view.addView(label, Ui.weight());
            check = new CheckBox(c);
            check.setClickable(false);
            check.setFocusable(false);
            view.addView(check);
        }
    }

    private final class AppAdapter extends BaseAdapter {
        private final Set<String> chosen;
        private final Map<String, Drawable> icons = new HashMap<>();
        private List<AppEntry> all = new ArrayList<>();
        private List<AppEntry> shown = new ArrayList<>();
        private String query = "";

        AppAdapter(Set<String> chosen) {
            this.chosen = chosen;
        }

        void setAll(List<AppEntry> apps) {
            all = apps;
            filter(query);
        }

        void filter(String q) {
            query = q.trim().toLowerCase(Locale.ROOT);
            List<AppEntry> out = new ArrayList<>();
            for (AppEntry e : all) {
                if (query.isEmpty() || e.label.toLowerCase(Locale.ROOT).contains(query) || e.pkg.contains(query)) {
                    out.add(e);
                }
            }
            shown = out;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public AppEntry getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row row;
            View v = convertView;
            if (v == null) {
                row = new Row(parent.getContext());
                v = row.view;
                v.setTag(row);
            } else {
                row = (Row) v.getTag();
            }
            AppEntry e = shown.get(position);
            row.label.setText(e.label);
            row.check.setChecked(chosen.contains(e.pkg));
            Drawable d = icons.get(e.pkg);
            if (d == null) {
                try {
                    d = getPackageManager().getApplicationIcon(e.pkg);
                    icons.put(e.pkg, d);
                } catch (Exception ignored) {
                    d = null;
                }
            }
            row.icon.setImageDrawable(d);
            return v;
        }
    }
}
