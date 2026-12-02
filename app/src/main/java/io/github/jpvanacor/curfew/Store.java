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
    /**
     * Allowances: schedule id to what was used in each of its times (the time's key to milliseconds).
     * Allowance has the rules.
     */
    public final Map<String, Map<Long, Long>> usage = new HashMap<>();
    /** What was used changed since it was last written. */
    private boolean usageDirty;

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
        usage.clear();
        usageDirty = false;
        try {
            JSONObject all = new JSONObject(prefs.getString("usage", "{}"));
            Iterator<String> ids = all.keys();
            while (ids.hasNext()) {
                String id = ids.next();
                JSONObject one = all.optJSONObject(id);
                if (one == null) {
                    continue;
                }
                Map<Long, Long> used = new HashMap<>();
                Iterator<String> keys = one.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    try {
                        used.put(Long.parseLong(key), Math.max(0, one.getLong(key)));
                    } catch (Exception ignored) {
                        // A damaged entry.
                    }
                }
                usage.put(id, used);
            }
        } catch (Exception ignored) {
            // Nothing used.
        }
    }

    /** What was used in each time of this schedule: the map itself, to add to. */
    public Map<Long, Long> usageOf(String id) {
        Map<Long, Long> used = usage.get(id);
        if (used == null) {
            used = new HashMap<>();
            usage.put(id, used);
        }
        return used;
    }

    public void touchUsage() {
        usageDirty = true;
    }

    public boolean usageDirty() {
        return usageDirty;
    }

    /**
     * Writes what was used, without the times that are long over and the schedules that are gone.
     *
     * @param today days since 1970, in the phone's time zone
     */
    public synchronized void saveUsage(long today) {
        JSONObject all = new JSONObject();
        for (Iterator<Map.Entry<String, Map<Long, Long>>> it = usage.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Map<Long, Long>> e = it.next();
            Allowance.prune(e.getValue(), today);
            if (e.getValue().isEmpty() || find(e.getKey()) == null) {
                it.remove();
                continue;
            }
            try {
                JSONObject one = new JSONObject();
                for (Map.Entry<Long, Long> u : e.getValue().entrySet()) {
                    one.put(String.valueOf(u.getKey()), u.getValue().longValue());
                }
                all.put(e.getKey(), one);
            } catch (Exception ignored) {
                // Skip.
            }
        }
        prefs.edit().putString("usage", all.toString()).apply();
        usageDirty = false;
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
