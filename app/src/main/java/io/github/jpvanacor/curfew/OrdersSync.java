package io.github.jpvanacor.curfew;

import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the hours the Orders of the Day app hands over and keeps today's promise up to date (OrdersLink has the rules).
 * Orders says when it has new hours (OrdersReceiver); besides that, Curfew asks when it starts, when it is opened and a
 * few times a day. Everything here runs on the main thread, except the question to Orders itself.
 */
final class OrdersSync {
    static final String AUTHORITY = "io.github.jpvanacor.orders.plan";
    private static final Uri URI = Uri.parse("content://" + AUTHORITY + "/windows");
    /** For the times Orders' message was missed. */
    private static final long POLL_MS = 6L * 60 * 60 * 1000;
    /** A question to Orders that got no answer in this long is given up on. */
    private static final long STUCK_MS = 60_000;
    private static final int MAX_DATA = 200_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean asked = true;
    private static boolean pulling;
    private static long pulledElapsed = -1;
    /**
     * Orders has answered (or was given up on) since Curfew started or Follow Orders was switched on. Until then
     * today's promise is not added to: it should start from Orders' hours, not from whatever was at hand before.
     */
    private static boolean settled;
    private static String parsedFrom;
    /** What Orders sent, per ready-made schedule: firm, the stretches strict mode holds; soft, the user's picks; all, both. */
    private static Map<String, List<OrdersLink.Span>> firm;
    private static Map<String, List<OrdersLink.Span>> soft;
    private static Map<String, List<OrdersLink.Span>> all;
    private static Runnable listener;

    private OrdersSync() {
    }

    /** What Orders answered. */
    private static final class Pulled {
        final String data;
        final long at;

        Pulled(String data, long at) {
            this.data = data;
            this.at = at;
        }
    }

    /** Orders has new hours, or the user wants them now: ask at the next look. */
    static void changed() {
        asked = true;
    }

    /** The screen to draw again when new hours arrive, or null. */
    static void listen(Runnable onNewHours) {
        listener = onNewHours;
    }

    /** Called before each look at the schedules. */
    static void refresh(Context context, Store st, ZonedDateTime now, long wallNow, long elapsed) {
        if (!st.follow) {
            settled = false;
            return;
        }
        if (pulling && elapsed - pulledElapsed >= STUCK_MS) {
            // No answer: go on with the hours Curfew has.
            pulling = false;
            settled = true;
        }
        if (!pulling && (asked || pulledElapsed < 0 || elapsed - pulledElapsed > POLL_MS)) {
            asked = false;
            pulling = true;
            pulledElapsed = elapsed;
            final Context app = context.getApplicationContext();
            // Not on the main thread: if Orders has to be started to answer, it can take a moment.
            new Thread(() -> {
                final Pulled got = pull(app);
                MAIN.post(() -> arrived(app, got));
            }, "orders-hours").start();
        }
        if (settled) {
            // Before any new hours are taken in: what Orders said until now is what today's promise holds on to.
            promise(st, now, wallNow);
        }
    }

    private static void arrived(Context app, Pulled got) {
        pulling = false;
        Store st = Store.get(app);
        boolean first = !settled;
        settled = true;
        boolean news = got != null && !(got.at == st.ordersAt && got.data.equals(st.ordersData));
        if (news) {
            st.ordersData = got.data;
            st.ordersAt = got.at;
            st.saveOrders();
        }
        if (!st.follow || !(news || first)) {
            return;
        }
        promise(st, Engine.now(), Engine.wallNow());
        WatchService.start(app);
        if (listener != null) {
            listener.run();
        }
    }

    /** True while the hours Orders sent can be used. */
    static boolean hasOrders(Store st, long wallNow) {
        return OrdersLink.fresh(st.ordersAt, wallNow);
    }

    private static void parse(Store st) {
        if (all != null && st.ordersData.equals(parsedFrom)) {
            return;
        }
        firm = OrdersLink.parse(st.ordersData);
        soft = OrdersLink.parseSoft(st.ordersData);
        all = new HashMap<>();
        for (String id : Presets.ids()) {
            List<OrdersLink.Span> both = new ArrayList<>(of(firm, id));
            both.addAll(of(soft, id));
            all.put(id, OrdersLink.merge(both));
        }
        parsedFrom = st.ordersData;
    }

    private static List<OrdersLink.Span> of(Map<String, List<OrdersLink.Span>> map, String id) {
        List<OrdersLink.Span> spans = map.get(id);
        return spans != null ? spans : new ArrayList<>();
    }

    /**
     * The hours a ready-made schedule blocks during: Orders' while they are fresh (firm and soft alike), otherwise
     * its fixed weekly times.
     */
    static List<OrdersLink.Span> source(Store st, Schedule s, ZonedDateTime now, long wallNow) {
        if (hasOrders(st, wallNow)) {
            parse(st);
            return of(all, s.id);
        }
        return OrdersLink.weekly(s.windows, now);
    }

    /**
     * The hours strict mode holds: the same without Orders' soft stretches, which are the user's pick in Orders
     * until they end. The fixed weekly times are all firm.
     */
    static List<OrdersLink.Span> firm(Store st, Schedule s, ZonedDateTime now, long wallNow) {
        if (hasOrders(st, wallNow)) {
            parse(st);
            return of(firm, s.id);
        }
        return OrdersLink.weekly(s.windows, now);
    }

    /** What is left today of Orders' soft stretches for this schedule: shown, never promised. */
    static List<OrdersLink.Span> softToday(Store st, Schedule s, ZonedDateTime now, long wallNow) {
        if (!hasOrders(st, wallNow)) {
            return new ArrayList<>();
        }
        parse(st);
        return OrdersLink.today(of(soft, s.id), wallNow, OrdersLink.midnight(now));
    }

    /**
     * Today's firm hours for each ready-made schedule that is in the list and switched on (OrdersLink.accept).
     * Soft stretches are never promised.
     */
    private static void promise(Store st, ZonedDateTime now, long wallNow) {
        long midnight = OrdersLink.midnight(now);
        boolean changed = false;
        for (String id : Presets.ids()) {
            Schedule s = st.find(id);
            List<OrdersLink.Span> next = s != null && s.enabled
                    ? OrdersLink.accept(st.promised.get(id), firm(st, s, now, wallNow), wallNow, midnight, st.strict)
                    : new ArrayList<>();
            if (!OrdersLink.write(next).equals(OrdersLink.write(st.promised.get(id)))) {
                st.promised.put(id, next);
                changed = true;
            }
        }
        if (changed) {
            st.savePromised();
        }
    }

    /**
     * Asks Orders for its hours. Null when there is no answer.
     * The answer is taken only from the Orders app itself: the provider has to belong to its package, and with Orders
     * on the phone no other app can carry that name. What a wrong answer could do is bounded anyway: OrdersLink cuts
     * every stretch at 14 hours and never lets one loosen a strict block.
     */
    private static Pulled pull(Context context) {
        try {
            ProviderInfo info = context.getPackageManager().resolveContentProvider(AUTHORITY, 0);
            if (info == null || !Presets.ORDERS.equals(info.packageName)) {
                return null;
            }
            try (Cursor c = context.getContentResolver().query(URI, null, null, null, null)) {
                if (c == null || !c.moveToFirst()) {
                    return null;
                }
                String data = c.getString(c.getColumnIndexOrThrow("data"));
                long at = c.getLong(c.getColumnIndexOrThrow("at"));
                return data == null || data.length() > MAX_DATA || at <= 0 ? null : new Pulled(data, at);
            }
        } catch (Exception e) {
            // Orders is not installed, is older than this, or did not answer: the hours Curfew has go on.
            return null;
        }
    }
}
