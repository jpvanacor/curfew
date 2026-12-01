package android.content;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** SharedPreferences kept in a map, so a "restart" of the app reads back what was saved. */
public final class FakePrefs implements SharedPreferences {
    public final Map<String, Object> map = new HashMap<>();

    @Override
    public Map<String, ?> getAll() {
        return map;
    }

    @Override
    public String getString(String key, String def) {
        Object v = map.get(key);
        return v instanceof String ? (String) v : def;
    }

    @Override
    public Set<String> getStringSet(String key, Set<String> def) {
        return def;
    }

    @Override
    public int getInt(String key, int def) {
        Object v = map.get(key);
        return v instanceof Integer ? (Integer) v : def;
    }

    @Override
    public long getLong(String key, long def) {
        Object v = map.get(key);
        return v instanceof Long ? (Long) v : def;
    }

    @Override
    public float getFloat(String key, float def) {
        return def;
    }

    @Override
    public boolean getBoolean(String key, boolean def) {
        Object v = map.get(key);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    @Override
    public boolean contains(String key) {
        return map.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new Editor() {
            private final Map<String, Object> next = new HashMap<>();

            @Override
            public Editor putString(String key, String value) {
                next.put(key, value);
                return this;
            }

            @Override
            public Editor putStringSet(String key, Set<String> values) {
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                next.put(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                next.put(key, value);
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                next.put(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                next.put(key, null);
                return this;
            }

            @Override
            public Editor clear() {
                return this;
            }

            @Override
            public boolean commit() {
                apply();
                return true;
            }

            @Override
            public void apply() {
                for (Map.Entry<String, Object> e : next.entrySet()) {
                    if (e.getValue() == null) {
                        map.remove(e.getKey());
                    } else {
                        map.put(e.getKey(), e.getValue());
                    }
                }
            }
        };
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }
}
