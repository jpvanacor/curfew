package io.github.jpvanacor.curfew;

/**
 * Stands in for the app's generated resource numbers with resources Android itself has, so the screens can be built
 * without the Android build tools. The app uses only these four.
 */
public final class R {
    private R() {
    }

    public static final class drawable {
        public static final int ic_stat_curfew = android.R.drawable.ic_dialog_info;
    }

    public static final class string {
        public static final int app_name = android.R.string.untitled;
    }

    public static final class style {
        public static final int BlockTheme = android.R.style.Theme_DeviceDefault;
        public static final int AppTheme = android.R.style.Theme_DeviceDefault;
    }
}
