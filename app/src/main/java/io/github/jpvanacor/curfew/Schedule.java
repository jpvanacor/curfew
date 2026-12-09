package io.github.jpvanacor.curfew;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** One blocking schedule: its times in the week, and which apps. */
public final class Schedule {
    public String id;
    public String name;
    /** The times in the week when it blocks. Each has its own days. */
    public List<Window> windows = new ArrayList<>();
    /** False: block the apps on the list. True: block everything except the apps on the list. */
    public boolean allowMode;
    public Set<String> apps = new LinkedHashSet<>();
    public boolean enabled = true;
    /**
     * Read from what versions 1.6 to 1.9 stored and never written again: the minutes of the allowance such a schedule
     * had. Store turns those schedules off and moves their apps to the timed list (Store.moveAllowances).
     */
    int oldAllowance;

    public static Schedule newDefault(int number) {
        Schedule s = new Schedule();
        s.id = UUID.randomUUID().toString();
        s.name = "Block " + number;
        s.windows.add(new Window(ScheduleMath.WEEKDAYS, 8 * 60, 12 * 60));
        s.allowMode = false;
        s.enabled = true;
        return s;
    }

    public Schedule copy() {
        Schedule s = new Schedule();
        s.id = id;
        s.name = name;
        for (Window w : windows) {
            s.windows.add(w.copy());
        }
        s.allowMode = allowMode;
        s.enabled = enabled;
        s.apps = new LinkedHashSet<>(apps);
        return s;
    }

    /** Minutes left if one of its times is running now, otherwise -1. Ignores the enabled switch. */
    public int remainingMinutes(ZonedDateTime now) {
        int dayIndex = now.getDayOfWeek().getValue() - 1;
        int minute = now.getHour() * 60 + now.getMinute();
        return ScheduleMath.remainingMinutes(windows, dayIndex, minute);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        JSONArray times = new JSONArray();
        for (Window w : windows) {
            JSONObject t = new JSONObject();
            t.put("days", w.days);
            t.put("start", w.start);
            t.put("end", w.end);
            times.put(t);
        }
        o.put("windows", times);
        o.put("allowMode", allowMode);
        o.put("enabled", enabled);
        JSONArray list = new JSONArray();
        for (String p : apps) {
            list.put(p);
        }
        o.put("apps", list);
        return o;
    }

    public static Schedule fromJson(JSONObject o) {
        Schedule s = new Schedule();
        s.id = o.optString("id", "");
        if (s.id.isEmpty()) {
            s.id = UUID.randomUUID().toString();
        }
        s.name = o.optString("name", "Block");
        JSONArray times = o.optJSONArray("windows");
        if (times != null) {
            for (int i = 0; i < times.length(); i++) {
                JSONObject t = times.optJSONObject(i);
                if (t != null) {
                    s.windows.add(new Window(t.optInt("days", 0) & ScheduleMath.ALL_DAYS,
                            clampMinute(t.optInt("start", 0)), clampMinute(t.optInt("end", 0))));
                }
            }
        } else if (o.has("days")) {
            // Version 1.1 kept one time on the schedule itself.
            s.windows.add(new Window(o.optInt("days", ScheduleMath.ALL_DAYS) & ScheduleMath.ALL_DAYS,
                    clampMinute(o.optInt("start", 0)), clampMinute(o.optInt("end", 0))));
        }
        s.allowMode = o.optBoolean("allowMode", false);
        s.enabled = o.optBoolean("enabled", true);
        s.oldAllowance = clampMinute(o.optInt("limit", 0));
        JSONArray list = o.optJSONArray("apps");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                String p = list.optString(i, "");
                if (!p.isEmpty()) {
                    s.apps.add(p);
                }
            }
        }
        return s;
    }

    private static int clampMinute(int m) {
        return Math.max(0, Math.min(ScheduleMath.MINUTES_PER_DAY - 1, m));
    }
}
