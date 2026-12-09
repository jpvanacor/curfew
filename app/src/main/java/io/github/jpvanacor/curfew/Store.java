package io.github.jpvanacor.curfew;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Everything Curfew keeps: one copy in memory, written through to SharedPreferences. */
public final class Store {
    private static final String PREFS = "curfew";
    private static Store instance;

    public final List<Schedule> schedules = new ArrayList<>();
    public boolean strict;
    /** Strict mode: schedule id to the SystemClock.elapsedRealtime() at which its lock ends. */
    public final Map<String, Long> locks = new HashMap<>();
    /** The boot the locks belong to. elapsedRealtime() starts again at every boot. */
    public int lockBoot = -1;
    /** Follow Orders: the three ready-made schedules take each day's hours from the Orders of the Day app. */
    public boolean follow;
    /** What Orders last handed over (OrdersLink has the format), and when Orders wrote it (wall clock). */
    public String ordersData = "";
    public long ordersAt;
    /** Today's promise for each ready-made schedule: in strict mode it only grows (OrdersLink.accept). */
    public final Map<String, List<OrdersLink.Span>> promised = new HashMap<>();
    /** Timed apps: the list, the limit, the block and what is waiting (Timed has the rules). */
    public final Timed.Rules timed = new Timed.Rules();
    /** The session of the timed apps that is running, or whose block is running. Null when they are free. */
    public Timed.Session session;

    private final SharedPreferences prefs;

    private Store(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    public static synchronized Store get(Context context) {
        if (instance == null) {
            instance = new Store(context);
        }
        return instance;
    }

    private void load() {
        schedules.clear();
        try {
            JSONArray list = new JSONArray(prefs.getString("schedules", "[]"));
            for (int i = 0; i < list.length(); i++) {
                schedules.add(Schedule.fromJson(list.getJSONObject(i)));
            }
        } catch (Exception ignored) {
            // A broken list starts empty rather than crashing the blocker.
        }
        // The routine changed: a ready-made schedule that still has the times it came with gets the new ones.
        boolean refreshed = false;
        for (Schedule s : schedules) {
            List<Window> next = Presets.refreshed(s.id, s.windows);
            if (next != null) {
                s.windows = next;
                refreshed = true;
            }
        }
        if (refreshed) {
            saveSchedules();
        }
        strict = prefs.getBoolean("strict", false);
        locks.clear();
        try {
            JSONObject o = new JSONObject(prefs.getString("locks", "{}"));
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                locks.put(key, o.getLong(key));
            }
        } catch (Exception ignored) {
            // No locks.
        }
        lockBoot = prefs.getInt("lockBoot", -1);
        follow = prefs.getBoolean("follow", false);
        ordersData = prefs.getString("ordersData", "");
        ordersAt = prefs.getLong("ordersAt", 0);
        promised.clear();
        for (String id : Presets.ids()) {
            promised.put(id, OrdersLink.read(prefs.getString("promised." + id, "")));
        }
        loadTimed();
        moveAllowances();
    }

    private void loadTimed() {
        Timed.Rules r = timed;
        r.apps.clear();
        try {
            JSONObject o = new JSONObject(prefs.getString("timed", "{}"));
            r.on = o.optBoolean("on", false);
            r.onSince = stamp(o.optJSONArray("onSince"));
            r.offAsked = stamp(o.optJSONArray("offAsked"));
            r.limit = Timed.clampLimit(o.optInt("limit", Timed.DEFAULT_LIMIT));
            r.limitNext = Math.max(0, Math.min(Timed.MAX_LIMIT, o.optInt("limitNext", 0)));
            r.limitAsked = stamp(o.optJSONArray("limitAsked"));
            r.block = Timed.clampBlock(o.optInt("block", Timed.DEFAULT_BLOCK));
            r.blockNext = Math.max(0, Math.min(Timed.MAX_BLOCK, o.optInt("blockNext", 0)));
            r.blockAsked = stamp(o.optJSONArray("blockAsked"));
            JSONObject apps = o.optJSONObject("apps");
            if (apps != null) {
                Iterator<String> keys = apps.keys();
                while (keys.hasNext()) {
                    String pkg = keys.next();
                    JSONObject a = apps.optJSONObject(pkg);
                    Timed.App app = new Timed.App(a == null ? null : stamp(a.optJSONArray("added")));
                    app.leaving = a == null ? null : stamp(a.optJSONArray("leaving"));
                    r.apps.put(pkg, app);
                }
            }
        } catch (Exception ignored) {
            // A broken entry: the timed apps start switched off rather than crashing the blocker.
            r.on = false;
        }
        session = null;
        try {
            String text = prefs.getString("session", "");
            if (!text.isEmpty()) {
                JSONObject o = new JSONObject(text);
                Timed.Session s = new Timed.Session();
                s.start = stamp(o.optJSONArray("start"));
                s.minutes = o.optInt("minutes", 0);
                s.block = o.optInt("block", 0);
                session = s.start == null || s.minutes <= 0 ? null : s;
            }
        } catch (Exception ignored) {
            // No session.
        }
    }

    /**
     * Versions 1.6 to 1.9 let a schedule give its apps some minutes in each of its times. That allowance is gone:
     * such a schedule is switched off and says so in its name, so it never starts to block for its whole time, and
     * the apps it listed go on the timed list, which stays as it was: switched off until the user turns it on.
     */
    private void moveAllowances() {
        boolean moved = false;
        for (Schedule s : schedules) {
            if (s.oldAllowance <= 0 || Presets.isPreset(s.id)) {
                continue;
            }
            s.oldAllowance = 0;
            s.enabled = false;
            s.name = s.name + " (was an allowance)";
            if (!s.allowMode && !timed.on) {
                for (String pkg : s.apps) {
                    if (!timed.apps.containsKey(pkg)) {
                        timed.apps.put(pkg, new Timed.App(null));
                    }
                }
            }
            moved = true;
        }
        if (moved) {
            saveSchedules();
            saveTimed();
        }
        if (prefs.contains("usage")) {
            prefs.edit().remove("usage").apply();
        }
    }

    private static Timed.Stamp stamp(JSONArray a) {
        if (a == null || a.length() < 3) {
            return null;
        }
        return new Timed.Stamp(a.optLong(0), a.optLong(1), a.optInt(2, -1));
    }

    private static JSONArray stamp(Timed.Stamp s) {
        return s == null ? null : new JSONArray().put(s.wall).put(s.elapsed).put(s.boot);
    }

    public synchronized void saveTimed() {
        Timed.Rules r = timed;
        try {
            JSONObject o = new JSONObject();
            o.put("on", r.on);
            o.putOpt("onSince", stamp(r.onSince));
            o.putOpt("offAsked", stamp(r.offAsked));
            o.put("limit", r.limit);
            o.put("limitNext", r.limitNext);
            o.putOpt("limitAsked", stamp(r.limitAsked));
            o.put("block", r.block);
            o.put("blockNext", r.blockNext);
            o.putOpt("blockAsked", stamp(r.blockAsked));
            JSONObject apps = new JSONObject();
            for (Map.Entry<String, Timed.App> e : r.apps.entrySet()) {
                JSONObject a = new JSONObject();
                a.putOpt("added", stamp(e.getValue().added));
                a.putOpt("leaving", stamp(e.getValue().leaving));
                apps.put(e.getKey(), a);
            }
            o.put("apps", apps);
            prefs.edit().putString("timed", o.toString()).apply();
        } catch (Exception ignored) {
            // Kept in memory; written with the next change.
        }
    }

    public synchronized void saveSession() {
        Timed.Session s = session;
        if (s == null) {
            prefs.edit().remove("session").apply();
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("start", stamp(s.start));
            o.put("minutes", s.minutes);
            o.put("block", s.block);
            prefs.edit().putString("session", o.toString()).apply();
        } catch (Exception ignored) {
            // Kept in memory.
        }
    }

    public synchronized void saveFollow() {
        prefs.edit().putBoolean("follow", follow).apply();
    }

    public synchronized void saveOrders() {
        prefs.edit().putString("ordersData", ordersData).putLong("ordersAt", ordersAt).apply();
    }

    public synchronized void savePromised() {
        SharedPreferences.Editor e = prefs.edit();
        for (String id : Presets.ids()) {
            e.putString("promised." + id, OrdersLink.write(promised.get(id)));
        }
        e.apply();
    }

    public synchronized void saveSchedules() {
        JSONArray list = new JSONArray();
        for (Schedule s : schedules) {
            try {
                list.put(s.toJson());
            } catch (Exception ignored) {
                // Skip a schedule that cannot be written.
            }
        }
        prefs.edit().putString("schedules", list.toString()).apply();
    }

    public synchronized void saveStrict() {
        prefs.edit().putBoolean("strict", strict).apply();
    }

    public synchronized void saveLocks() {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Long> e : locks.entrySet()) {
            try {
                o.put(e.getKey(), e.getValue().longValue());
            } catch (Exception ignored) {
                // Skip.
            }
        }
        prefs.edit().putString("locks", o.toString()).putInt("lockBoot", lockBoot).apply();
    }

    public Schedule find(String id) {
        if (id == null) {
            return null;
        }
        for (Schedule s : schedules) {
            if (id.equals(s.id)) {
                return s;
            }
        }
        return null;
    }
}
