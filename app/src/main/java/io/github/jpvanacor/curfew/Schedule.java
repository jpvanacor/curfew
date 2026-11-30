package io.github.jpvanacor.curfew;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.ZonedDateTime;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** One blocking schedule: which days, from when to when, and which apps. */
public final class Schedule {
    public String id;
    public String name;
    /** Bit 0 is Monday ... bit 6 is Sunday: the days the block starts. */
    public int days;
    /** Minutes after midnight. */
    public int start;
    /** Minutes after midnight. Before start: ends the next day. Equal to start: lasts 24 hours. */
    public int end;
    /** False: block the apps on the list. True: block everything except the apps on the list. */
    public boolean allowMode;
    public Set<String> apps = new LinkedHashSet<>();
    public boolean enabled = true;

    public static Schedule newDefault(int number) {
        Schedule s = new Schedule();
        s.id = UUID.randomUUID().toString();
        s.name = "Block " + number;
        s.days = ScheduleMath.WEEKDAYS;
        s.start = 8 * 60;
        s.end = 12 * 60;
        s.allowMode = false;
        s.enabled = true;
        return s;
    }

    public Schedule copy() {
        Schedule s = new Schedule();
        s.id = id;
        s.name = name;
        s.days = days;
        s.start = start;
        s.end = end;
        s.allowMode = allowMode;
        s.enabled = enabled;
        s.apps = new LinkedHashSet<>(apps);
        return s;
    }

    /** Minutes left if the window is running at this moment, otherwise -1. Ignores the enabled switch. */
    public int remainingMinutes(ZonedDateTime now) {
        int dayIndex = now.getDayOfWeek().getValue() - 1;
        int minute = now.getHour() * 60 + now.getMinute();
        return ScheduleMath.remainingMinutes(days, start, end, dayIndex, minute);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("days", days);
        o.put("start", start);
        o.put("end", end);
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
        s.days = o.optInt("days", ScheduleMath.ALL_DAYS) & ScheduleMath.ALL_DAYS;
        s.start = clampMinute(o.optInt("start", 0));
        s.end = clampMinute(o.optInt("end", 0));
        s.allowMode = o.optBoolean("allowMode", false);
        s.enabled = o.optBoolean("enabled", true);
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
