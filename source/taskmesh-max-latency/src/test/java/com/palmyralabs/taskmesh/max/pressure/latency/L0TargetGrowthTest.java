package com.palmyralabs.taskmesh.max.pressure.latency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

class L0TargetGrowthTest {

    private static final PressureBand TT = new PressureBand(293, 352);
    private static final double TARGET = 322.5;
    private static final double HOLD_LOW = 306.4;
    private static final double HOLD_HIGH = 338.6;
    private static final double L0 = 28.291;

    private static ModelReading reading(LatencyHistory history, double l0) {
        PressureView view = new PressureView(260, TT, false, 1, Double.NaN, true, Mode.NORMAL, 5, 19, l0, 1);
        return new ModelReading(history, 260, 5, TARGET, 352, HOLD_LOW, HOLD_HIGH, 3, true, view);
    }

    private static LatencyHistory withBlocks(int count, double latency, double running, double docsPerSecond) {
        LatencyHistory history = new LatencyHistory();
        for (int i = 0; i < count; i++) {
            history.add(latency, false, running, docsPerSecond);
        }
        return history;
    }

    @Test
    void withoutInBandHistoryTheRateComesFromTheShareOfThreadTime() {
        ModelReading r = reading(new LatencyHistory(), L0);
        assertEquals(9, L0TargetGrowth.threadsThatGiveL0(r), "28.291 x 322.5 / 1000 / 0.93 = 9.8, rounded down");
    }

    @Test
    void withoutL0ThereIsNoJump() {
        assertEquals(0, L0TargetGrowth.threadsThatGiveL0(reading(new LatencyHistory(), Double.NaN)));
    }

    @Test
    void sixInBandBlocksGiveTheMeasuredDocsPerThread() {
        LatencyHistory busy = withBlocks(6, 325, 4.5, 12.6);
        assertEquals(10, L0TargetGrowth.threadsThatGiveL0(reading(busy, L0)), "2.8 docs per thread: 28.291 / 2.8");
        LatencyHistory slowTarget = withBlocks(6, 325, 6, 12.6);
        assertEquals(13, L0TargetGrowth.threadsThatGiveL0(reading(slowTarget, L0)), "a slow target needs more threads");
    }

    @Test
    void blocksOutsideTheHoldBandAndShortWindowsAreIgnored() {
        LatencyHistory history = withBlocks(5, 325, 6, 12.6);
        history.add(260, false, 3, 12);
        history.add(420, false, 3, 6);
        assertTrue(Double.isNaN(history.docsPerRunningThread(24, HOLD_LOW, HOLD_HIGH, 6)), "only five in band");
        history.add(330, false, 6, 12.6);
        assertEquals(2.1, history.docsPerRunningThread(24, HOLD_LOW, HOLD_HIGH, 6), 1e-9);
    }

    @Test
    void onlyTheNewestTwoMinutesCount() {
        LatencyHistory history = withBlocks(24, 325, 6, 12.6);
        for (int i = 0; i < MeasuredThreadRate.RATE_WINDOW_BLOCKS; i++) {
            history.add(325, false, 4.5, 12.6);
        }
        assertEquals(2.8, history.docsPerRunningThread(MeasuredThreadRate.RATE_WINDOW_BLOCKS, HOLD_LOW, HOLD_HIGH, 6),
                1e-9);
    }

    @Test
    void belowRGrowthClosesHalfTheGapToTheL0LevelWhenTheCurveIsSlower() {
        int alongCurve = firstGrowth(Double.NaN, 4);
        int withL0 = firstGrowth(L0, 4);
        assertEquals(Math.max(3, alongCurve), withL0, "4 -> 9: half the gap is 3");
    }

    @Test
    void atOrAboveTheL0LevelOnlyTheCurveGrows() {
        assertEquals(firstGrowth(Double.NaN, 9), firstGrowth(L0, 9));
        assertEquals(firstGrowth(Double.NaN, 12), firstGrowth(L0, 12));
    }

    @Test
    void addedThreadsThatDoNotRaiseTheRateStopThePush() {
        LatencyHistory flat = new LatencyHistory();
        flat.add(300, false, 6, 16.8);
        flat.add(330, false, 8, 17.4);
        assertTrue(flat.lastAddedThreadsStoppedRaisingRate(1, L0TargetGrowth.ADDED_THREAD_GAIN_SHARE),
                "0.3 docs/s per added thread against 2.8 per thread");
        LatencyHistory paying = new LatencyHistory();
        paying.add(300, false, 6, 16.8);
        paying.add(305, false, 8, 22.0);
        assertTrue(!paying.lastAddedThreadsStoppedRaisingRate(1, L0TargetGrowth.ADDED_THREAD_GAIN_SHARE),
                "2.6 docs/s per added thread");
        LatencyHistory cut = new LatencyHistory();
        cut.add(380, false, 8, 17.0);
        cut.add(320, false, 6, 16.0);
        assertTrue(!cut.lastAddedThreadsStoppedRaisingRate(1, L0TargetGrowth.ADDED_THREAD_GAIN_SHARE),
                "a cut is not an added thread");
    }

    @Test
    void inTheHoldBandBelowTheL0LevelGrowthStillWaitsNineBlocks() {
        long[] withL0 = growthAt(L0, 6, 315);
        assertTrue(withL0[0] >= 9, "latency in the band: no shortcut, was block " + withL0[0]);
    }

    @Test
    void betweenRAndTheBandBelowTheL0LevelGrowthNeedsThreeCalmBlocksNotNine() {
        long[] withL0 = growthAt(L0, 6, 300);
        long[] withoutL0 = growthAt(Double.NaN, 6, 300);
        assertTrue(withL0[0] <= 4, "grows after three calm blocks, was block " + withL0[0]);
        assertEquals(2, withL0[1], "6 -> 8: half the gap to 9, rounded up");
        assertTrue(withoutL0[0] >= 9, "the curve alone waits nine blocks, was block " + withoutL0[0]);
    }

    private static long[] growthAt(double l0, int threads, double latency) {
        CurvedPressureAdjuster model = CurvedPressureAdjuster.l0Target();
        for (long b = 1; b <= 20; b++) {
            PressureView view = new PressureView(latency, TT, false, b, Double.NaN, true, Mode.NORMAL, threads, 19, l0,
                    1);
            int step = model.step(view, threads);
            if (step != 0) {
                return new long[] { b, step };
            }
        }
        return new long[] { 99, 0 };
    }

    private static int firstGrowth(double l0, int threads) {
        CurvedPressureAdjuster model = CurvedPressureAdjuster.l0Target();
        for (long b = 1; b <= 12; b++) {
            PressureView view = new PressureView(260, TT, false, b, Double.NaN, true, Mode.NORMAL, threads, 19, l0, 1);
            int step = model.step(view, threads);
            if (step != 0) {
                return step;
            }
        }
        return 0;
    }
}
