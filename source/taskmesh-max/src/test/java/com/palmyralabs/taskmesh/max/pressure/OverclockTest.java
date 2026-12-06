package com.palmyralabs.taskmesh.max.pressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.max.pressure.UsageModeDetector.Mode;

/** OVERCLOCK (2026-12-06): a lifted target, entered by the tests, left on l0 or D after 3 consecutive blocks. */
class OverclockTest {

    private static final PressureBand BAND = new PressureBand(250, 450, 40);   // R 250, T 350, D 450, l0 40
    private static final PressureBand TT = new PressureBand(293, 352);

    private final List<UsageModeDetector.Block> history = new ArrayList<>();

    private Mode feed(CusSrDetector d, double bodyMs, double docsPerSecond, int nodes) {
        history.add(new UsageModeDetector.Block(0, bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond));
        return d.add(List.copyOf(history.subList(Math.max(0, history.size() - 3), history.size())), BAND, nodes);
    }

    private CusSrDetector inOverclock() {
        CusSrDetector d = new CusSrDetector("");
        for (int i = 0; i < 60 && d.mode() != Mode.OVERCLOCK; i++) {
            feed(d, 260, 80, 1);
        }
        assertEquals(Mode.OVERCLOCK, d.mode(), "a fast, free source reads OVERCLOCK");
        return d;
    }

    @Test
    void overclockLiftsTToTheHigherOfFivePercentAndHalfwayToD() {
        CurvedPressureModel m = CurvedPressureModel.defaults();
        assertEquals(350, m.target(BAND, Mode.NORMAL));
        assertEquals(350, m.target(BAND, Mode.COURTESY));
        assertEquals(400, m.target(BAND, Mode.OVERCLOCK), 1e-9, "halfway: 350 + 100 / 2");
        assertEquals(322.5 * 1.05, m.target(TT, Mode.OVERCLOCK), 1e-9, "5% above 322.5 beats 337.25");
        assertEquals(259, m.target(new PressureBand(250, 260), Mode.OVERCLOCK), 1e-9, "kept below D");
        assertEquals(322.5, m.target(TT, null));
    }

    @Test
    void overclockHoldsWhereNormalCuts() {
        CurvedPressureModel normal = CurvedPressureModel.defaults();
        CurvedPressureModel over = CurvedPressureModel.defaults();
        int cutN = 0;
        int cutO = 0;
        for (long b = 1; b <= 12; b++) {
            cutN += Math.min(0, normal.step("905",
                    new PressureView(380, 380, BAND, false, b, Double.NaN, true, 1000, Mode.NORMAL), 20));
            cutO += Math.min(0, over.step("905",
                    new PressureView(380, 380, BAND, false, b, Double.NaN, true, 1000, Mode.OVERCLOCK), 20));
        }
        assertTrue(cutN < 0, "NORMAL cuts above T: " + cutN);
        assertEquals(0, cutO, "OVERCLOCK holds below its lifted target");
    }

    @Test
    void threeBlocksAtOrBelowL0EndOverclock() {
        CusSrDetector d = inOverclock();
        assertEquals(Mode.OVERCLOCK, feed(d, 400, 40, 1));
        assertEquals(Mode.OVERCLOCK, feed(d, 400, 39, 1));
        assertEquals(Mode.NORMAL, feed(d, 400, 30, 1));
    }

    @Test
    void threeBlocksAboveDEndOverclock() {
        CusSrDetector d = inOverclock();
        assertEquals(Mode.OVERCLOCK, feed(d, 460, 90, 1));
        assertEquals(Mode.OVERCLOCK, feed(d, 470, 90, 1));
        assertEquals(Mode.NORMAL, feed(d, 455, 90, 1));
    }

    @Test
    void aBlockThatBreaksTheRunRestartsTheCount() {
        CusSrDetector d = inOverclock();
        feed(d, 400, 30, 1);
        feed(d, 400, 30, 1);
        feed(d, 400, 60, 1);
        feed(d, 460, 30, 1);
        feed(d, 400, 30, 1);
        assertEquals(Mode.OVERCLOCK, d.mode(), "two, a break, two");
        assertEquals(Mode.NORMAL, feed(d, 460, 30, 1), "the third in a row");
    }

    @Test
    void latencyBetweenTAndDKeepsOverclockWhileItPays() {
        CusSrDetector d = inOverclock();
        for (int i = 0; i < 40; i++) {
            assertEquals(Mode.OVERCLOCK, feed(d, 440, 45, 1), "block " + i);
        }
    }

    @Test
    void afterTheExitTheTestsStartAfresh() {
        CusSrDetector d = inOverclock();
        feed(d, 460, 90, 1);
        feed(d, 460, 90, 1);
        assertEquals(Mode.NORMAL, feed(d, 460, 90, 1));
        assertTrue(d.members().values().stream().allMatch(m -> m == Mode.NORMAL), "both tests reset: " + d.members());
        assertTrue(Double.isNaN(d.score()), "no score carried over");
    }

    @Test
    void theExitFollowsTheSharedL0() {
        CusSrDetector d = inOverclock();
        for (int i = 0; i < 5; i++) {
            assertEquals(Mode.OVERCLOCK, feed(d, 400, 30, 2), "30 is above 40 / 2");
        }
    }

    @Test
    void overclockDoesNotRaiseTheObservedL0() {
        PressureBand open = new PressureBand(250, 450);
        CusSrDetector d = new CusSrDetector("");
        for (int i = 0; i < 6; i++) {
            history.add(new UsageModeDetector.Block(0, 340, Double.NaN, Double.NaN, 100, 5, 40));
            d.add(List.copyOf(history.subList(Math.max(0, history.size() - 3), history.size())), open, 1);
        }
        assertEquals(40, d.l0());
        for (int i = 0; i < 60 && d.mode() != Mode.OVERCLOCK; i++) {
            history.add(new UsageModeDetector.Block(0, 260, Double.NaN, Double.NaN, 100, 5, 80));
            d.add(List.copyOf(history.subList(history.size() - 3, history.size())), open, 1);
        }
        assertEquals(Mode.OVERCLOCK, d.mode());
        double atEntry = d.l0();
        for (int i = 0; i < 10; i++) {
            history.add(new UsageModeDetector.Block(0, 300, Double.NaN, Double.NaN, 100, 5, 90));
            d.add(List.copyOf(history.subList(history.size() - 3, history.size())), open, 1);
        }
        assertEquals(atEntry, d.l0(), "not raised in OVERCLOCK");
        for (int i = 0; i < 5; i++) {
            history.add(new UsageModeDetector.Block(0, 300, Double.NaN, Double.NaN, 100, 5, atEntry + 5));
            assertEquals(Mode.OVERCLOCK,
                    d.add(List.copyOf(history.subList(history.size() - 3, history.size())), open, 1));
        }
    }
}
