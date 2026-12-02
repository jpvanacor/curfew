package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TickerTest {
    @Test
    public void theFirstLookAddsNothing() {
        Ticker t = new Ticker();
        assertEquals(0, t.step(5_000_000, true));
    }

    @Test
    public void theStretchBetweenTwoLooksCountsWhenTheAppWasInFrontAtBoth() {
        Ticker t = new Ticker();
        long at = 5_000_000;
        assertEquals(0, t.step(at, true));
        assertEquals(600, t.step(at += 600, true));
        assertEquals(600, t.step(at += 600, true));
        assertEquals(613, t.step(at += 613, true));
        // The app is left: the look that sees another app in front adds nothing.
        assertEquals(0, t.step(at += 600, false));
        assertEquals(0, t.step(at += 600, false));
        // Back in it: the look that first sees it adds nothing, the next ones do.
        assertEquals(0, t.step(at += 600, true));
        assertEquals(600, t.step(at += 600, true));
    }

    @Test
    public void aLongGapIsNotCountedInFull() {
        Ticker t = new Ticker();
        long at = 9_000_000;
        t.step(at, true);
        // The watcher was held up for a minute while the app stayed in front: only a little of it is counted.
        assertEquals(Ticker.MAX_STEP_MS, t.step(at += 60_000, true));
        assertEquals(600, t.step(at += 600, true));
        assertEquals(Ticker.MAX_STEP_MS, t.step(at += Ticker.MAX_STEP_MS, true));
        assertEquals(Ticker.MAX_STEP_MS - 1, t.step(at += Ticker.MAX_STEP_MS - 1, true));
    }

    @Test
    public void theScreenGoingOffStartsANewStretch() {
        Ticker t = new Ticker();
        long at = 1_000_000;
        t.step(at, true);
        assertEquals(600, t.step(at += 600, true));
        // Screen off, then on ten minutes later with the same app still in front.
        t.pause();
        assertEquals(0, t.step(at += 600_000, true));
        assertEquals(600, t.step(at += 600, true));
    }

    @Test
    public void aClockThatDoesNotMoveAddsNothing() {
        Ticker t = new Ticker();
        t.step(1_000, true);
        assertEquals(0, t.step(1_000, true));
        assertEquals(0, t.step(900, true));
        assertEquals(100, t.step(1_000, true));
    }

    @Test
    public void anHourInTheAppIsAnHourGiveOrTakeTheFirstLook() {
        Ticker t = new Ticker();
        long at = 77_000;
        long total = 0;
        for (int i = 0; i <= 6000; i++) {
            total += t.step(at, true);
            at += 600;
        }
        assertEquals(6000 * 600L, total);
        // 200 visits of 30 seconds each: what is missed is the stretch before the first look of each visit.
        Ticker u = new Ticker();
        long sum = 0;
        for (int visit = 0; visit < 200; visit++) {
            for (int i = 0; i < 50; i++) {
                sum += u.step(at, true);
                at += 600;
            }
            sum += u.step(at, false);
            at += 600;
        }
        long spent = 200 * 50 * 600L;
        assertTrue(sum <= spent);
        assertEquals(spent - 200 * 600L, sum);
    }
}
