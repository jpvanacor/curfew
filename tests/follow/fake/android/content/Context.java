package android.content;

import android.content.pm.PackageManager;

import java.util.HashMap;
import java.util.Map;

/** Stands in for the phone as Curfew's storage and its link to other apps see it. */
public class Context {
    public static final int MODE_PRIVATE = 0;

    public final Map<String, FakePrefs> prefs = new HashMap<>();
    public final PackageManager packages = new PackageManager();
    public final ContentResolver resolver = new ContentResolver();

    public Context getApplicationContext() {
        return this;
    }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        FakePrefs p = prefs.get(name);
        if (p == null) {
            p = new FakePrefs();
            prefs.put(name, p);
        }
        return p;
    }

    public PackageManager getPackageManager() {
        return packages;
    }

    public ContentResolver getContentResolver() {
        return resolver;
    }

    public String getPackageName() {
        return "io.github.jpvanacor.curfew";
    }
}
