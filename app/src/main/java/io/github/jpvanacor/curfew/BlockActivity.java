package io.github.jpvanacor.curfew;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The screen shown after Curfew closes a blocked app. */
public class BlockActivity extends Activity {
    public static final String EXTRA_PACKAGE = "pkg";
    public static final String EXTRA_UNTIL = "until";
    public static final String EXTRA_SCHEDULE = "schedule";
    public static final String EXTRA_GUARD = "guard";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        render();
    }

    private void render() {
        Intent in = getIntent();
        String pkg = in.getStringExtra(EXTRA_PACKAGE);
        long until = in.getLongExtra(EXTRA_UNTIL, 0);
        String schedule = in.getStringExtra(EXTRA_SCHEDULE);
        boolean guard = in.getBooleanExtra(EXTRA_GUARD, false);
        String time = until > 0 ? Ui.when(this, until) : "";

        LinearLayout root = Ui.column(this, 32);
        root.setGravity(Gravity.CENTER);
        root.setFitsSystemWindows(true);

        TextView title = Ui.title(this, guard ? "Locked" : appName(pkg) + " is blocked");
        title.setGravity(Gravity.CENTER);
        root.addView(title, Ui.fullWidth(this, 0, 12));

        String text;
        if (guard) {
            text = "Strict mode is on. Curfew's pages in Settings stay locked until " + time + ".";
        } else {
            text = "Free again at " + time + ".";
        }
        TextView body = Ui.body(this, text);
        body.setGravity(Gravity.CENTER);
        root.addView(body, Ui.fullWidth(this, 0, 4));

        if (schedule != null && !schedule.isEmpty()) {
            TextView from = Ui.small(this, "Schedule: " + schedule);
            from.setGravity(Gravity.CENTER);
            root.addView(from, Ui.fullWidth(this, 0, 24));
        }

        Button ok = new Button(this);
        ok.setText("OK");
        ok.setOnClickListener(v -> finish());
        root.addView(ok, Ui.fullWidth(this, 8, 0));

        Button open = new Button(this);
        open.setText("Open Curfew");
        open.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
        root.addView(open, Ui.fullWidth(this, 8, 0));

        setContentView(root);
    }

    private String appName(String pkg) {
        if (pkg == null) {
            return "This app";
        }
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
