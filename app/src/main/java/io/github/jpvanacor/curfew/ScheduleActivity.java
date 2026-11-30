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
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Create or edit one schedule. */
public class ScheduleActivity extends Activity {
    public static final String EXTRA_ID = "id";

    private Schedule draft;
    private boolean isNew;

    private EditText nameEdit;
    private final ToggleButton[] dayButtons = new ToggleButton[7];
    private Button startButton;
    private Button endButton;
    private TextView timeHint;
    private RadioButton allowOnly;
    private TextView modeHint;
    private Button appsButton;
    private TextView appsSummary;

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

        root.addView(Ui.section(this, "Days it starts"));
        LinearLayout days = Ui.row(this);
        for (int i = 0; i < 7; i++) {
            ToggleButton t = new ToggleButton(this);
            String label = ScheduleMath.dayShort(i);
            t.setTextOn(label);
            t.setTextOff(label);
            t.setChecked((draft.days & (1 << i)) != 0);
            t.setText(label);
            t.setTextSize(12);
            t.setAllCaps(false);
            t.setMinWidth(0);
            t.setMinimumWidth(0);
            t.setPadding(0, t.getPaddingTop(), 0, t.getPaddingBottom());
            days.addView(t, Ui.weight());
            dayButtons[i] = t;
        }
        root.addView(days, Ui.fullWidth(this, 0, 0));
        LinearLayout presets = Ui.row(this);
        presets.addView(preset("Every day", ScheduleMath.ALL_DAYS), Ui.weight());
        presets.addView(preset("Weekdays", ScheduleMath.WEEKDAYS), Ui.weight());
        presets.addView(preset("Weekend", ScheduleMath.WEEKEND), Ui.weight());
        root.addView(presets, Ui.fullWidth(this, 0, 0));

        root.addView(Ui.section(this, "Time"));
        LinearLayout times = Ui.row(this);
        startButton = new Button(this);
        startButton.setAllCaps(false);
        startButton.setOnClickListener(v -> pickTime(true));
        endButton = new Button(this);
        endButton.setAllCaps(false);
        endButton.setOnClickListener(v -> pickTime(false));
        times.addView(startButton, Ui.weight());
        times.addView(endButton, Ui.weight());
        root.addView(times, Ui.fullWidth(this, 0, 0));
        timeHint = Ui.small(this, "");
        root.addView(timeHint);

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
        updateTimes();
        updateApps();
    }

    private Button preset(String label, int mask) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setOnClickListener(v -> {
            for (int i = 0; i < 7; i++) {
                dayButtons[i].setChecked((mask & (1 << i)) != 0);
            }
        });
        return b;
    }

    private void pickTime(boolean start) {
        int m = start ? draft.start : draft.end;
        new TimePickerDialog(this, (picker, hour, minute) -> {
            if (start) {
                draft.start = hour * 60 + minute;
            } else {
                draft.end = hour * 60 + minute;
            }
            updateTimes();
        }, m / 60, m % 60, DateFormat.is24HourFormat(this)).show();
    }

    private void updateTimes() {
        startButton.setText("Start  " + ScheduleMath.hhmm(draft.start));
        endButton.setText("End  " + ScheduleMath.hhmm(draft.end));
        String hint;
        if (draft.end == draft.start) {
            hint = "Lasts 24 hours, until " + ScheduleMath.hhmm(draft.end) + " the next day.";
        } else if (draft.end < draft.start) {
            hint = "Ends the next day at " + ScheduleMath.hhmm(draft.end) + " ("
                    + ScheduleMath.duration(ScheduleMath.durationMinutes(draft.start, draft.end)) + ").";
        } else {
            hint = "Lasts " + ScheduleMath.duration(ScheduleMath.durationMinutes(draft.start, draft.end)) + ".";
        }
        timeHint.setText(hint);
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
                names.add(p);
            }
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
        if (draft.days == 0) {
            Ui.toast(this, "Pick at least one day.");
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
        int rem = draft.enabled ? draft.remainingMinutes(ZonedDateTime.now()) : -1;
        if (Store.get(this).strict && rem >= 0) {
            new AlertDialog.Builder(this)
                    .setTitle("This starts now")
                    .setMessage("Strict mode is on, so this schedule will be locked until "
                            + ScheduleMath.hhmm(draft.end) + ". You won't be able to change or delete it before then.")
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
        BlockerService.poke();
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
        int days = 0;
        for (int i = 0; i < 7; i++) {
            if (dayButtons[i].isChecked()) {
                days |= 1 << i;
            }
        }
        draft.days = days;
        draft.allowMode = allowOnly.isChecked();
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
