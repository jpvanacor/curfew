package android.os;

import java.util.concurrent.LinkedBlockingQueue;

/** Stands in for the main thread's queue: what is posted waits until the simulation runs it. */
public class Handler {
    public static final LinkedBlockingQueue<Runnable> POSTED = new LinkedBlockingQueue<>();

    public Handler(Looper looper) {
    }

    public final boolean post(Runnable r) {
        POSTED.add(r);
        return true;
    }
}
