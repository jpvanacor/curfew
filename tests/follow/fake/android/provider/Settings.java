package android.provider;

import android.content.ContentResolver;

public final class Settings {
    private Settings() {
    }

    public static final class Global {
        public static final String BOOT_COUNT = "boot_count";
        /** The simulation restarts the phone by adding one. */
        public static int bootCount = 7;

        private Global() {
        }

        public static int getInt(ContentResolver resolver, String name) {
            return bootCount;
        }
    }
}
