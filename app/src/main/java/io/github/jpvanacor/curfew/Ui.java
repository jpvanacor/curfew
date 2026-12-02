package io.github.jpvanacor.curfew;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZoneId;

/** Small helpers to build the screens in code, so there are no layout files to keep in sync. */
final class Ui {
    static final int GREEN = 0xFF2E9D4F;
    static final int RED = 0xFFD93B3B;
    static final int CARD = 0x1F8A8A8A;
    static final int CARD_RUNNING = 0x332E9D4F;

    private Ui() {
    }

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context c, int paddingDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, paddingDp);
        l.setPadding(p, p, p, p);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    static LinearLayout.LayoutParams fullWidth(Context c, int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topDp);
        lp.bottomMargin = dp(c, bottomDp);
        return lp;
    }

    static TextView text(Context c, CharSequence s, int appearance) {
        TextView t = new TextView(c);
        t.setTextAppearance(appearance);
        t.setText(s);
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = text(c, s, android.R.style.TextAppearance_DeviceDefault_Large);
        t.setTextSize(28);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(c, 8));
        return t;
    }

    static TextView section(Context c, CharSequence s) {
        TextView t = text(c, s, android.R.style.TextAppearance_DeviceDefault_Medium);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(c, 22), 0, dp(c, 6));
        return t;
    }

    static TextView body(Context c, CharSequence s) {
        return text(c, s, android.R.style.TextAppearance_DeviceDefault_Medium);
    }

    static TextView small(Context c, CharSequence s) {
        TextView t = text(c, s, android.R.style.TextAppearance_DeviceDefault_Small);
        t.setPadding(0, dp(c, 2), 0, dp(c, 2));
        return t;
    }

    static GradientDrawable rounded(Context c, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, 14));
        return g;
    }

    /** "12:00" today, or with the weekday when it is another day. */
    static String when(Context c, long millis) {
        int flags = DateUtils.FORMAT_SHOW_TIME;
        if (!isToday(millis)) {
            flags |= DateUtils.FORMAT_SHOW_WEEKDAY;
        }
        return DateUtils.formatDateTime(c, millis, flags);
    }

    /**
     * True if that moment is on today's date in the phone's time zone. Worked out here, by the app's own clock, so
     * that it is the same on every version of Android (older ones do it with a class Android has since retired).
     */
    static boolean isToday(long millis) {
        ZoneId zone = ZoneId.systemDefault();
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
                .equals(Instant.ofEpochMilli(Engine.wallNow()).atZone(zone).toLocalDate());
    }

    static void toast(Context c, CharSequence s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }
}
