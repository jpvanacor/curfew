package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The phone's apps in a dialog, to tick, with a search field. A schedule and the timed apps both choose with it. */
final class AppPicker {
    interface Done {
        void chosen(Set<String> apps);
    }

    private AppPicker() {
    }

    static void show(Activity activity, String title, Set<String> current, Done done) {
        final Set<String> chosen = new HashSet<>(current);
        LinearLayout box = Ui.column(activity, 12);
        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setHint("Search apps");
        box.addView(search, Ui.fullWidth(activity, 0, 4));
        TextView loading = Ui.small(activity, "Loading apps…");
        box.addView(loading);
        ListView list = new ListView(activity);
        int height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.55f);
        box.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height));
        final AppAdapter adapter = new AppAdapter(activity.getPackageManager(), chosen);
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
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("OK", (dialog, which) -> done.chosen(chosen))
                .setNegativeButton("Cancel", null)
                .show();
        final Set<String> firstChosen = new HashSet<>(chosen);
        new Thread(() -> {
            List<AppEntry> apps = loadApps(activity, firstChosen);
            activity.runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                adapter.setAll(apps);
            });
        }).start();
    }

    /** The names of these apps, by name, the first eight: "Instagram, TikTok and 3 more". */
    static String labels(Context context, Collection<String> packages) {
        PackageManager pm = context.getPackageManager();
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

    /** Apps with an icon on the home screen, chosen ones first, then by name. */
    private static List<AppEntry> loadApps(Context context, Set<String> chosen) {
        PackageManager pm = context.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, AppEntry> byPackage = new HashMap<>();
        for (ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            if (r.activityInfo == null) {
                continue;
            }
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(context.getPackageName()) || byPackage.containsKey(pkg)) {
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

    private static final class AppAdapter extends BaseAdapter {
        private final PackageManager pm;
        private final Set<String> chosen;
        private final Map<String, Drawable> icons = new HashMap<>();
        private List<AppEntry> all = new ArrayList<>();
        private List<AppEntry> shown = new ArrayList<>();
        private String query = "";

        AppAdapter(PackageManager pm, Set<String> chosen) {
            this.pm = pm;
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
                    d = pm.getApplicationIcon(e.pkg);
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
