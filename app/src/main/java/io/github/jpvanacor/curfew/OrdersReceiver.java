package io.github.jpvanacor.curfew;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Orders of the Day says its hours changed. Anyone can send this, and all it does is make Curfew read the hours again,
 * from the Orders app itself.
 */
public class OrdersReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        OrdersSync.changed();
        WatchService.start(context);
    }
}
