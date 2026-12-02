package io.github.jpvanacor.curfew;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Follow Orders: reading the hours Orders sends, and what strict mode lets a same-day change do. */
public class OrdersLinkTest {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final long MIN = 60_000L;
    private static final long HOUR = 60 * MIN;

    /** Tuesday 1 December 2026, 00:00. */
    private static final ZonedDateTime TUE = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZONE);

    private static long at(int day, int hour, int minute) {
        return TUE.plusDays(day).plusHours(hour).plusMinutes(minute).toInstant().toEpochMilli();
    }

    private static OrdersLink.Span span(long start, long end) {
        return new OrdersLink.Span(start, end);
    }

    private static List<OrdersLink.Span> list(OrdersLink.Span... spans) {
        return new ArrayList<>(Arrays.asList(spans));
    }

    private static String text(List<OrdersLink.Span> spans) {
        return OrdersLink.write(spans);
    }

    private static String line(String kind, long start, long end) {
        return kind + "|" + start + "|" + end;
    }

    private static boolean covers(List<OrdersLink.Span> spans, long t) {
        return OrdersLink.runningEnd(spans, t) >= 0;
    }

    @Test
    public void readsOrdersLinesIntoTheThreeSchedules() {
        String data = String.join("\n",
                line("N", at(-1, 22, 15), at(-1, 22, 30)),
                line("N", at(-1, 22, 30), at(-1, 22, 45)),
                line("N", at(-1, 22, 45), at(0, 6, 45)),
                line("S", at(0, 8, 45), at(0, 10, 0)),
                line("W", at(0, 10, 0), at(0, 11, 50)),
                line("W", at(0, 13, 0), at(0, 19, 0)),
                line("S", at(0, 20, 20), at(0, 20, 50)));
        Map<String, List<OrdersLink.Span>> m = OrdersLink.parse(data);
        // Wind-down, reading in bed and sleep touch: one night.
        assertEquals(text(list(span(at(-1, 22, 15), at(0, 6, 45)))), text(m.get(Presets.SCREENS_OFF)));
        assertEquals(text(list(span(at(0, 8, 45), at(0, 10, 0)), span(at(0, 20, 20), at(0, 20, 50)))),
                text(m.get(Presets.STUDY)));
        assertEquals(text(list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 0)))),
                text(m.get(Presets.WORK)));
    }

    @Test
    public void softStretchesAreReadApartFromTheFirmOnes() {
        // Wednesday at the office: the morning study is the user's pick in Orders (it can still turn into the gym).
        String data = String.join("\n",
                line("S", at(0, 8, 45), at(0, 10, 0)),
                line("s", at(1, 7, 25), at(1, 7, 50)),
                line("s", at(1, 7, 50), at(1, 8, 30)),
                line("W", at(1, 10, 0), at(1, 11, 50)),
                line("S", at(2, 8, 45), at(2, 10, 0)),
                line("s", at(3, 7, 0), at(5, 7, 0)),
                "s|x|y",
                line("w", at(1, 13, 0), at(1, 19, 0)),
                line("n", at(1, 22, 15), at(2, 6, 45)));
        Map<String, List<OrdersLink.Span>> firm = OrdersLink.parse(data);
        Map<String, List<OrdersLink.Span>> soft = OrdersLink.parseSoft(data);
        assertEquals(text(list(span(at(0, 8, 45), at(0, 10, 0)), span(at(2, 8, 45), at(2, 10, 0)))), text(firm.get(Presets.STUDY)));
        assertEquals(text(list(span(at(1, 10, 0), at(1, 11, 50)))), text(firm.get(Presets.WORK)));
        // The two soft lines that touch are one stretch; the one that claims two days is cut at 14 hours like any other.
        assertEquals(text(list(span(at(1, 7, 25), at(1, 8, 30)), span(at(3, 7, 0), at(3, 21, 0)))), text(soft.get(Presets.STUDY)));
        // Only study has soft stretches: a small w or n is not a kind.
        assertTrue(soft.get(Presets.WORK).isEmpty());
        assertTrue(soft.get(Presets.SCREENS_OFF).isEmpty());
        assertTrue(firm.get(Presets.SCREENS_OFF).isEmpty());
        for (String id : Presets.ids()) {
            assertTrue(OrdersLink.parseSoft(null).get(id).isEmpty());
            assertTrue(OrdersLink.parseSoft("").get(id).isEmpty());
        }
    }

    /** A soft stretch blocks while Orders has it, in strict mode too, and is gone the moment Orders drops it. */
    @Test
    public void aSoftStretchIsBlockedButNeverHeld() {
        long midnight = at(2, 0, 0);
        List<OrdersLink.Span> firm = list(span(at(1, 10, 0), at(1, 11, 50)));
        List<OrdersLink.Span> soft = list(span(at(1, 7, 25), at(1, 8, 30)));
        List<OrdersLink.Span> all = new ArrayList<>(firm);
        all.addAll(soft);
        all = OrdersLink.merge(all);

        // The day's promise is made from the firm stretches only.
        List<OrdersLink.Span> promised = OrdersLink.accept(null, firm, at(1, 0, 1), midnight, true);
        assertEquals(text(firm), text(promised));

        // 07:30, strict mode: it blocks (the whole source says so), and nothing holds it (the firm part says nothing).
        long now = at(1, 7, 30);
        assertEquals(at(1, 8, 30), OrdersLink.endOf(all, promised, now, true));
        assertEquals(-1, OrdersLink.endOf(firm, promised, now, true));
        // The gym is picked in Orders: the soft stretch is gone from what Orders sends, and with it the block.
        assertEquals(-1, OrdersLink.endOf(firm, OrdersLink.accept(promised, firm, now, midnight, true), now, true));
        // The firm block later that day is held as always, also if Orders drops it.
        now = at(1, 10, 30);
        assertEquals(at(1, 11, 50), OrdersLink.endOf(new ArrayList<>(), OrdersLink.accept(promised, new ArrayList<>(), now, midnight, true), now, true));
    }

    @Test
    public void linesThatMakeNoSenseAreSkipped() {
        String data = String.join("\n",
                "",
                "hello",
                "S|abc|def",
                "S|" + at(0, 9, 0),
                "X|" + at(0, 9, 0) + "|" + at(0, 10, 0),
                line("S", at(0, 10, 0), at(0, 9, 0)),
                line("S", at(0, 9, 0), at(0, 9, 0)),
                line("S", -5, at(0, 9, 0)),
                line("S", 0, 1000),
                "  " + line("W", at(0, 13, 0), at(0, 14, 0)) + "  ",
                line("S", at(0, 8, 0), at(0, 9, 0)) + "|more|fields");
        Map<String, List<OrdersLink.Span>> m = OrdersLink.parse(data);
        assertEquals(text(list(span(at(0, 8, 0), at(0, 9, 0)))), text(m.get(Presets.STUDY)));
        assertEquals(text(list(span(at(0, 13, 0), at(0, 14, 0)))), text(m.get(Presets.WORK)));
        assertTrue(m.get(Presets.SCREENS_OFF).isEmpty());
        for (String id : Presets.ids()) {
            assertTrue(OrdersLink.parse(null).get(id).isEmpty());
            assertTrue(OrdersLink.parse("").get(id).isEmpty());
        }
    }

    @Test
    public void noStretchIsBelievedPastFourteenHours() {
        // One line that claims two days.
        Map<String, List<OrdersLink.Span>> m = OrdersLink.parse(line("S", at(0, 8, 0), at(2, 8, 0)));
        assertEquals(text(list(span(at(0, 8, 0), at(0, 22, 0)))), text(m.get(Presets.STUDY)));
        // One damaged line that claims ten days does not swallow tomorrow's real block.
        m = OrdersLink.parse(line("S", at(0, 8, 0), at(10, 8, 0)) + "\n" + line("S", at(1, 9, 0), at(1, 10, 0)));
        assertEquals(text(list(span(at(0, 8, 0), at(0, 22, 0)), span(at(1, 9, 0), at(1, 10, 0)))), text(m.get(Presets.STUDY)));
        // Many short lines that touch and add up to two days.
        StringBuilder sb = new StringBuilder();
        for (int h = 0; h < 48; h++) {
            sb.append(line("N", at(0, 0, 0) + h * HOUR, at(0, 0, 0) + (h + 1) * HOUR)).append('\n');
        }
        m = OrdersLink.parse(sb.toString());
        assertEquals(text(list(span(at(0, 0, 0), at(0, 14, 0)))), text(m.get(Presets.SCREENS_OFF)));
        // The real longest one, a sick day's night, is kept whole.
        m = OrdersLink.parse(line("N", at(0, 21, 30), at(1, 8, 30)));
        assertEquals(text(list(span(at(0, 21, 30), at(1, 8, 30)))), text(m.get(Presets.SCREENS_OFF)));
    }

    @Test
    public void aFloodOfLinesIsCutShort() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            long start = at(0, 0, 0) + i * 10 * MIN;
            sb.append(line("W", start, start + 5 * MIN)).append('\n');
        }
        assertEquals(400, OrdersLink.parse(sb.toString()).get(Presets.WORK).size());
    }

    @Test
    public void hoursAreUsedForSixDays() {
        long now = at(0, 12, 0);
        assertFalse(OrdersLink.fresh(0, now));
        assertFalse(OrdersLink.fresh(-1, now));
        assertTrue(OrdersLink.fresh(now, now));
        assertTrue(OrdersLink.fresh(now - 6 * 24 * HOUR + MIN, now));
        assertFalse(OrdersLink.fresh(now - 6 * 24 * HOUR, now));
        // The phone's clock was set back a little: still fine. Set back a lot: not believed.
        assertTrue(OrdersLink.fresh(now + 30 * MIN, now));
        assertFalse(OrdersLink.fresh(now + 2 * HOUR, now));
    }

    @Test
    public void mergeJoinsWhatOverlapsOrTouches() {
        List<OrdersLink.Span> out = OrdersLink.merge(list(
                span(at(0, 13, 0), at(0, 14, 0)),
                span(at(0, 8, 0), at(0, 9, 0)),
                span(at(0, 9, 0), at(0, 10, 0)),
                span(at(0, 13, 30), at(0, 13, 45)),
                span(at(0, 13, 50), at(0, 15, 0)),
                span(at(0, 20, 0), at(0, 20, 0)),
                span(at(0, 21, 0), at(0, 20, 0))));
        assertEquals(text(list(span(at(0, 8, 0), at(0, 10, 0)), span(at(0, 13, 0), at(0, 15, 0)))), text(out));
        assertTrue(OrdersLink.merge(new ArrayList<>()).isEmpty());
    }

    @Test
    public void mergeKeepsExactlyTheSameMoments() {
        Random r = new Random(7);
        for (int round = 0; round < 300; round++) {
            List<OrdersLink.Span> in = new ArrayList<>();
            int n = r.nextInt(8);
            for (int i = 0; i < n; i++) {
                long start = at(0, 0, 0) + r.nextInt(48 * 12) * 5 * MIN;
                in.add(span(start, start + (r.nextInt(40) - 2) * 5 * MIN));
            }
            List<OrdersLink.Span> out = OrdersLink.merge(in);
            for (int i = 0; i < out.size(); i++) {
                assertTrue(out.get(i).end > out.get(i).start);
                if (i > 0) {
                    assertTrue("in order, with a gap between", out.get(i).start > out.get(i - 1).end);
                }
            }
            for (long t = at(0, 0, 0) - HOUR; t < at(2, 12, 0); t += 5 * MIN) {
                boolean before = false;
                for (OrdersLink.Span s : in) {
                    before |= s.start <= t && t < s.end;
                }
                assertEquals(before, covers(out, t));
            }
        }
    }

    @Test
    public void runningEndIsTheEndOfTheStretchThatHoldsThisMoment() {
        List<OrdersLink.Span> spans = list(span(at(0, 8, 45), at(0, 10, 0)), span(at(0, 20, 20), at(0, 20, 50)));
        assertEquals(-1, OrdersLink.runningEnd(spans, at(0, 8, 44)));
        assertEquals(at(0, 10, 0), OrdersLink.runningEnd(spans, at(0, 8, 45)));
        assertEquals(at(0, 10, 0), OrdersLink.runningEnd(spans, at(0, 9, 59)));
        assertEquals(-1, OrdersLink.runningEnd(spans, at(0, 10, 0)));
        assertEquals(at(0, 20, 50), OrdersLink.runningEnd(spans, at(0, 20, 30)));
        assertEquals(-1, OrdersLink.runningEnd(null, at(0, 9, 0)));
        assertEquals(-1, OrdersLink.runningEnd(new ArrayList<>(), at(0, 9, 0)));
    }

    @Test
    public void todayIsWhatStartsBeforeMidnightAndHasNotEnded() {
        long midnight = OrdersLink.midnight(TUE.plusHours(9));
        assertEquals(at(1, 0, 0), midnight);
        List<OrdersLink.Span> spans = list(
                span(at(-1, 22, 15), at(0, 6, 45)),
                span(at(0, 8, 45), at(0, 10, 0)),
                span(at(0, 22, 15), at(1, 6, 45)),
                span(at(1, 8, 45), at(1, 10, 0)));
        // 09:00: last night is over, the study block runs, tonight is still today, tomorrow's study is not.
        assertEquals(text(list(span(at(0, 8, 45), at(0, 10, 0)), span(at(0, 22, 15), at(1, 6, 45)))),
                text(OrdersLink.today(spans, at(0, 9, 0), midnight)));
        // 03:00: last night still runs.
        assertEquals(3, OrdersLink.today(spans, at(0, 3, 0), midnight).size());
        assertTrue(OrdersLink.today(null, at(0, 3, 0), midnight).isEmpty());
    }

    @Test
    public void withoutStrictModeTodayIsSimplyWhatOrdersSaysNow() {
        long midnight = at(1, 0, 0);
        List<OrdersLink.Span> promised = list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 0)));
        List<OrdersLink.Span> source = list(span(at(0, 13, 0), at(0, 17, 0)));
        assertEquals(text(source), text(OrdersLink.accept(promised, source, at(0, 9, 0), midnight, false)));
        assertTrue(OrdersLink.accept(promised, new ArrayList<>(), at(0, 9, 0), midnight, false).isEmpty());
        assertEquals(-1, OrdersLink.endOf(source, promised, at(0, 10, 30), false));
        assertEquals(at(0, 17, 0), OrdersLink.endOf(source, promised, at(0, 14, 0), false));
    }

    @Test
    public void strictModeOnlyAddsOrLengthensTodaysBlocks() {
        long midnight = at(1, 0, 0);
        long now = at(0, 9, 0);
        List<OrdersLink.Span> promised = list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 0)));

        // A block dropped today stays.
        List<OrdersLink.Span> out = OrdersLink.accept(promised, new ArrayList<>(), now, midnight, true);
        assertEquals(text(promised), text(out));

        // A block made shorter today keeps its length: at both ends.
        out = OrdersLink.accept(promised, list(span(at(0, 10, 30), at(0, 11, 0)), span(at(0, 13, 0), at(0, 17, 0))),
                now, midnight, true);
        assertEquals(text(promised), text(out));

        // A block made longer today grows.
        out = OrdersLink.accept(promised, list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 40))),
                now, midnight, true);
        assertEquals(text(list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 40)))), text(out));

        // A block that moves later today: the old hours stay and the new ones are added.
        out = OrdersLink.accept(promised, list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 14, 0), at(0, 20, 0))),
                now, midnight, true);
        assertEquals(text(list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 20, 0)))), text(out));

        // A new block today is added.
        out = OrdersLink.accept(promised, list(span(at(0, 20, 20), at(0, 20, 50))), now, midnight, true);
        assertEquals(3, out.size());
        assertEquals(at(0, 20, 50), out.get(2).end);

        // Tomorrow's hours are not promised today, so they can still get shorter today.
        out = OrdersLink.accept(promised, list(span(at(1, 10, 0), at(1, 19, 0))), now, midnight, true);
        assertEquals(text(promised), text(out));

        // What has ended is forgotten.
        out = OrdersLink.accept(promised, new ArrayList<>(), at(0, 12, 0), midnight, true);
        assertEquals(text(list(span(at(0, 13, 0), at(0, 19, 0)))), text(out));
    }

    @Test
    public void shorterHoursStartTheNextDay() {
        // Tuesday evening Orders already has Wednesday as a day off: no work, a later night.
        List<OrdersLink.Span> promised = list(span(at(0, 22, 15), at(1, 6, 45)));
        List<OrdersLink.Span> work = new ArrayList<>();
        // Wednesday 00:00:01: the new day's promise is made from what Orders says. Nothing is carried over but the
        // night that is still running.
        ZonedDateTime wed = TUE.plusDays(1).plusSeconds(1);
        long now = wed.toInstant().toEpochMilli();
        long midnight = OrdersLink.midnight(wed);
        assertEquals(at(2, 0, 0), midnight);
        assertTrue(OrdersLink.accept(list(span(at(0, 10, 0), at(0, 19, 0))), work, now, midnight, true).isEmpty());
        List<OrdersLink.Span> night = OrdersLink.accept(promised, list(span(at(0, 22, 15), at(1, 7, 30)),
                span(at(1, 23, 15), at(2, 7, 30))), now, midnight, true);
        assertEquals(text(list(span(at(0, 22, 15), at(1, 7, 30)), span(at(1, 23, 15), at(2, 7, 30)))), text(night));
    }

    /** A whole Tuesday in strict mode, with the changes Orders can make during it. */
    @Test
    public void aStrictDay() {
        long midnight = at(1, 0, 0);
        List<OrdersLink.Span> lastNight = list(span(at(-1, 22, 15), at(0, 6, 45)));
        List<OrdersLink.Span> night = list(span(at(-1, 22, 15), at(0, 6, 45)), span(at(0, 22, 15), at(1, 6, 45)));
        List<OrdersLink.Span> study = list(span(at(0, 8, 45), at(0, 10, 0)), span(at(0, 20, 20), at(0, 20, 50)));
        List<OrdersLink.Span> work = list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 0)));

        // 00:00:01, with last night's block still running: today's promise.
        long now = at(0, 0, 0) + 1000;
        List<OrdersLink.Span> pNight = OrdersLink.accept(lastNight, night, now, midnight, true);
        List<OrdersLink.Span> pStudy = OrdersLink.accept(null, study, now, midnight, true);
        List<OrdersLink.Span> pWork = OrdersLink.accept(null, work, now, midnight, true);
        assertEquals(text(night), text(pNight));
        assertEquals(text(study), text(pStudy));
        assertEquals(text(work), text(pWork));
        assertEquals(at(0, 6, 45), OrdersLink.endOf(night, pNight, at(0, 3, 0), true));

        // 07:00: the day is marked sick in Orders. No study, no work, and the night starts at 21:30 and ends at 08:30.
        now = at(0, 7, 0);
        List<OrdersLink.Span> sickNight = list(span(at(0, 21, 30), at(1, 8, 30)));
        List<OrdersLink.Span> none = new ArrayList<>();
        pNight = OrdersLink.accept(pNight, sickNight, now, midnight, true);
        pStudy = OrdersLink.accept(pStudy, none, now, midnight, true);
        pWork = OrdersLink.accept(pWork, none, now, midnight, true);
        assertEquals("the night got longer at both ends", text(sickNight), text(pNight));
        assertEquals("study stays", text(study), text(pStudy));
        assertEquals("work stays", text(work), text(pWork));
        assertEquals(at(0, 10, 0), OrdersLink.endOf(none, pStudy, at(0, 9, 0), true));
        assertEquals(at(0, 11, 50), OrdersLink.endOf(none, pWork, at(0, 10, 30), true));
        assertEquals(-1, OrdersLink.endOf(none, pWork, at(0, 12, 0), true));
        // The same morning without strict mode: the blocks are gone.
        assertEquals(-1, OrdersLink.endOf(none, OrdersLink.accept(pWork, none, now, midnight, false), at(0, 10, 30), false));

        // 15:00: the work timer says work will end at 19:40.
        now = at(0, 15, 0);
        List<OrdersLink.Span> late = list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 19, 40)));
        pWork = OrdersLink.accept(pWork, late, now, midnight, true);
        assertEquals(text(list(span(at(0, 13, 0), at(0, 19, 40)))), text(pWork));
        assertEquals(at(0, 19, 40), OrdersLink.endOf(late, pWork, now, true));

        // 16:00: the timer is stopped by hand, so Orders says work ended at 16:00. The block runs to 19:40 all the same.
        now = at(0, 16, 0);
        List<OrdersLink.Span> early = list(span(at(0, 10, 0), at(0, 11, 50)), span(at(0, 13, 0), at(0, 16, 0)));
        pWork = OrdersLink.accept(pWork, early, now, midnight, true);
        assertEquals(text(list(span(at(0, 13, 0), at(0, 19, 40)))), text(pWork));
        assertEquals(at(0, 19, 40), OrdersLink.endOf(early, pWork, at(0, 18, 30), true));
        assertEquals(-1, OrdersLink.endOf(early, pWork, at(0, 19, 40), true));

        // Wednesday 00:00:01: Wednesday's work is what Orders says, and Tuesday's is gone.
        ZonedDateTime wed = TUE.plusDays(1).plusSeconds(1);
        List<OrdersLink.Span> wedWork = list(span(at(1, 10, 0), at(1, 11, 50)), span(at(1, 13, 0), at(1, 18, 0)));
        pWork = OrdersLink.accept(pWork, wedWork, wed.toInstant().toEpochMilli(), OrdersLink.midnight(wed), true);
        assertEquals(text(wedWork), text(pWork));
    }

    /** Whatever Orders sends during a strict day, no moment that was promised for later today is lost. */
    @Test
    public void strictPromiseNeverLosesAMomentStillAhead() {
        Random r = new Random(11);
        long midnight = at(1, 0, 0);
        for (int round = 0; round < 200; round++) {
            List<OrdersLink.Span> promised = new ArrayList<>();
            long now = at(0, 0, 0);
            for (int step = 0; step < 12; step++) {
                now += r.nextInt(120) * MIN;
                if (now >= midnight) {
                    break;
                }
                List<OrdersLink.Span> source = new ArrayList<>();
                int n = r.nextInt(5);
                for (int i = 0; i < n; i++) {
                    long start = at(0, 0, 0) + r.nextInt(36 * 12) * 5 * MIN;
                    source.add(span(start, start + (1 + r.nextInt(60)) * 5 * MIN));
                }
                source = OrdersLink.merge(source);
                List<OrdersLink.Span> next = OrdersLink.accept(promised, source, now, midnight, true);
                for (long t = now; t < at(2, 0, 0); t += 5 * MIN) {
                    boolean was = covers(promised, t);
                    boolean says = covers(OrdersLink.today(source, now, midnight), t);
                    assertEquals("exactly what was promised plus what Orders says for today", was || says, covers(next, t));
                    if (covers(next, t)) {
                        assertTrue(OrdersLink.endOf(source, next, t, true) > t);
                    }
                }
                // Without strict mode it is only what Orders says.
                assertEquals(text(OrdersLink.merge(OrdersLink.today(source, now, midnight))),
                        text(OrdersLink.accept(promised, source, now, midnight, false)));
                promised = next;
            }
        }
    }

    @Test
    public void theFixedWeeklyTimesGiveTheSameAnswerAsBefore() {
        // Minute by minute for nine days: the ready-made schedules end when their weekly rule says.
        for (String id : Presets.ids()) {
            List<Window> windows = Presets.windows(id);
            for (int m = 0; m < 9 * 24 * 60; m += 7) {
                ZonedDateTime now = TUE.minusDays(2).plusMinutes(m);
                long wall = now.toInstant().toEpochMilli();
                int rem = ScheduleMath.remainingMinutes(windows, now.getDayOfWeek().getValue() - 1,
                        now.getHour() * 60 + now.getMinute());
                long expected = rem < 0 ? -1 : now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(rem).toInstant().toEpochMilli();
                assertEquals(id + " at " + now, expected, OrdersLink.runningEnd(OrdersLink.weekly(windows, now), wall));
            }
        }
    }

    @Test
    public void weeklyTimesThatRunPastMidnightOrLastADay() {
        // Friday 23:15 to Saturday 07:30, seen from Saturday 03:00 (it started yesterday).
        List<Window> night = Arrays.asList(new Window(1 << 4, 23 * 60 + 15, 7 * 60 + 30));
        ZonedDateTime sat = TUE.plusDays(4).plusHours(3);
        assertEquals(text(list(span(at(3, 23, 15), at(4, 7, 30)))), text(OrdersLink.weekly(night, sat)));
        // Same start and end: 24 hours.
        List<Window> day = Arrays.asList(new Window(1 << 1, 9 * 60, 9 * 60));
        assertEquals(text(list(span(at(0, 9, 0), at(1, 9, 0)))), text(OrdersLink.weekly(day, TUE.plusHours(12))));
        assertTrue(OrdersLink.weekly(new ArrayList<>(), TUE).isEmpty());
    }

    @Test
    public void thePromiseIsKeptAsText() {
        List<OrdersLink.Span> spans = list(span(at(0, 8, 45), at(0, 10, 0)), span(at(0, 22, 15), at(1, 6, 45)));
        assertEquals(text(spans), text(OrdersLink.read(OrdersLink.write(spans))));
        assertEquals("", OrdersLink.write(null));
        assertEquals("", OrdersLink.write(new ArrayList<>()));
        assertTrue(OrdersLink.read(null).isEmpty());
        assertTrue(OrdersLink.read("").isEmpty());
        // Damaged text loses the damaged entries only.
        assertEquals(text(list(span(100, 200))), text(OrdersLink.read("x,100-200,300-,-5,400-350,abc-def")));
    }
}
