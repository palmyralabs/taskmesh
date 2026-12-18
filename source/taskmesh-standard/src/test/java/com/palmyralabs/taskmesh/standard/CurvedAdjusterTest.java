/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

class CurvedAdjusterTest {

    private static final PressureBand BAND = new PressureBand(250, 450);

    private long block;

    private int step(CurvedPressureAdjuster m, double latency, int n, Mode mode) {
        return m.step(new PressureView(latency, BAND, false, ++block, Double.NaN, true, mode), n);
    }

    private int blocksToGrow(CurvedPressureAdjuster m, double latency, int n, Mode mode) {
        for (int i = 1; i <= 30; i++) {
            if (step(m, latency, n, mode) > 0) {
                return i;
            }
        }
        return 0;
    }

    @Test
    void belowRGrowthWaitsThreeBlocksAndFromRNine() {
        assertTrue(blocksToGrow(CurvedPressureAdjuster.everyBlockAboveD(), 150, 20, Mode.NORMAL) <= 4,
                "stage 1: about 3 blocks");
        int s2 = blocksToGrow(CurvedPressureAdjuster.everyBlockAboveD(), 300, 20, Mode.NORMAL);
        assertTrue(s2 >= 9, "stage 2: at least 9 blocks: " + s2);
    }

    @Test
    void fromRCourtesyGrowsByHalfSteps() {
        CurvedPressureAdjuster normal = CurvedPressureAdjuster.everyBlockAboveD();
        CurvedPressureAdjuster courtesy = CurvedPressureAdjuster.everyBlockAboveD();
        int gN = 0;
        int gC = 0;
        for (int i = 0; i < 30 && (gN == 0 || gC == 0); i++) {
            int a = step(normal, 280, 40, Mode.NORMAL);
            int b = step(courtesy, 280, 40, Mode.COURTESY);
            gN = gN == 0 ? Math.max(0, a) : gN;
            gC = gC == 0 ? Math.max(0, b) : gC;
        }
        assertTrue(gN > 0 && gC > 0, "both grow: " + gN + ", " + gC);
        assertTrue(gC < gN, "COURTESY steps are smaller: " + gC + " < " + gN);
    }

    @Test
    void aBlockAboveDCuts() {
        assertTrue(step(CurvedPressureAdjuster.everyBlockAboveD(), 600, 20, Mode.NORMAL) < 0);
    }

    @Test
    void growthNeverStepsOverTheBandTop() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        int g = 0;
        for (int i = 0; i < 30 && g == 0; i++) {
            g = step(m, 330, 40, Mode.NORMAL);
        }
        assertTrue(g > 0 && g <= 4, "grew by " + g);
        assertTrue(step(CurvedPressureAdjuster.everyBlockAboveD(), 150, 20, Mode.NORMAL) >= 0);
    }

    private static ModelReading readingAt(double latest) {
        PressureView view = new PressureView(latest, BAND, false, 1, Double.NaN, true, Mode.NORMAL);
        return new ModelReading(new LatencyHistory(), latest, 20, 350, 450, 332.5, 367.5, 9, false, view);
    }

    private static double aboveDCutShare(double latest) {
        return DropCurve.aboveDCutShare(readingAt(latest));
    }

    private static double aboveDCutLimit(double latest) {
        return DropCurve.aboveDCutLimit(readingAt(latest));
    }

    @Test
    void theAboveDCutShareRisesOnAConvexCurveFromTenToFiftyPercent() {
        assertEquals(0.10, aboveDCutShare(350), 1e-9, "at T");
        assertEquals(0.50, aboveDCutShare(525), 1e-9, "at one and a half T");
        assertEquals(0.50, aboveDCutShare(900), 1e-9, "capped beyond");
        double quarter = aboveDCutShare(393.75);
        double half = aboveDCutShare(437.5);
        double threeQuarters = aboveDCutShare(481.25);
        assertTrue(quarter < half && half < threeQuarters, "rising");
        assertTrue(half < 0.30, "convex: below the straight line's 30% halfway: " + half);
        assertTrue(half - quarter < threeQuarters - half, "steeper further out");
    }

    @Test
    void theAboveDCutLimitRisesOnTheSameCurveFromFifteenToSixtyFivePercent() {
        assertEquals(0.15, aboveDCutLimit(350), 1e-9, "at T");
        assertEquals(0.65, aboveDCutLimit(525), 1e-9, "at one and a half T");
        assertEquals(0.65, aboveDCutLimit(900), 1e-9, "capped beyond");
        assertTrue(aboveDCutLimit(437.5) < 0.40, "convex");
    }

    @Test
    void noAboveDCutTakesMoreThanSixtyFivePercentOfTheAllotment() {
        assertEquals(-21, stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 900, 32, 10));
        assertEquals(-16, stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 900, 32, Double.NaN));
    }

    @Test
    void justOverDTheLimitKeepsAnIdleAllotmentFromBeingDroppedAtOnce() {
        double latest = 460;
        int fromShare = (int) Math.round((20 - 4) + 4 * aboveDCutShare(latest));
        int limit = (int) Math.round(20 * aboveDCutLimit(latest));
        assertTrue(limit < fromShare, limit + " < " + fromShare);
        assertEquals(-limit, stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), latest, 20, 4));
    }

    private int stepWithReadings(CurvedPressureAdjuster m, double latency, int n, double running,
            double readingsPerSecond) {
        return m.step(new PressureView(latency, BAND, false, ++block, Double.NaN, true, Mode.NORMAL, running,
                readingsPerSecond), n);
    }

    @Test
    void whileStillDrainingAnAboveDCutStopsAtTheThreadsTheSourceCarriesAtTarget() {
        int floor = (int) Math.round(60 * 350 / 1000.0 / FormulaThreadRate.SOURCE_SHARE_OF_THREAD_TIME);
        assertEquals(-(32 - floor), stepWithReadings(CurvedPressureAdjuster.everyBlockAboveD(), 900, 32, 40, 60));
        assertEquals(-16, stepWithReadings(CurvedPressureAdjuster.everyBlockAboveD(), 900, 32, 40, 20),
                "a low floor does not bind");
        assertEquals(0, stepWithReadings(CurvedPressureAdjuster.everyBlockAboveD(), 900, 12, 20, 60),
                "at or under the floor: no cut");
    }

    @Test
    void onceSettledAnAboveDCutIgnoresTheFloor() {
        assertEquals(-6, stepWithReadings(CurvedPressureAdjuster.everyBlockAboveD(), 900, 12, 12, 60));
    }

    @Test
    void theExcursionSumsTheLatencyAboveALevelSinceItLastFellToZero() {
        LatencyHistory h = new LatencyHistory();
        for (double latency : new double[] { 380, 300, 360, 370, 350 }) {
            h.add(latency, false);
        }
        LatencyHistory.Excursion all = h.excursionAbove(340, 5);
        assertEquals(20 + 30 + 10, all.sum(), 1e-9, "380 is cancelled by 300; then 20, 30, 10");
        assertEquals((360 + 370 + 350) / 3.0, all.mean(), 1e-9);
        assertEquals(10, h.excursionAbove(340, 1).sum(), 1e-9, "only the newest block");
        assertTrue(Double.isNaN(h.excursionAbove(400, 5).mean()), "never above");
    }

    @Test
    void noisyBlocksAroundTheTopOfTheHoldBandDoNotCut() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        double[] noisy = { 360, 345, 375, 330, 370, 340, 365, 335, 372, 350, 362, 338 };
        for (int i = 0; i < 12; i++) {
            step(m, 340, 20, Mode.NORMAL);
        }
        for (double latency : noisy) {
            assertEquals(0, step(m, latency, 20, Mode.NORMAL) < 0 ? 1 : 0, "no cut at " + latency);
        }
    }

    @Test
    void aSustainedRiseAboveTheHoldBandCutsOnceItsExcessAddsUp() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        for (int i = 0; i < 12; i++) {
            step(m, 340, 20, Mode.NORMAL);
        }
        assertEquals(0, step(m, 395, 20, Mode.NORMAL), "27.5 over the band: not yet");
        assertEquals(0, step(m, 395, 20, Mode.NORMAL), "55 over: not yet");
        assertTrue(step(m, 395, 20, Mode.NORMAL) < 0, "82.5 over 70: cut");
        assertTrue(m.rule().startsWith("cut:"), m.rule());
    }

    @Test
    void aBlockFarAboveDCutsAtOnce() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        for (int i = 0; i < 12; i++) {
            step(m, 340, 20, Mode.NORMAL);
        }
        assertTrue(step(m, 600, 20, Mode.NORMAL) < 0);
        assertEquals("cut:above-D", m.rule());
    }

    @Test
    void aCutSettlesOnTheFirstBlockThatRanNoMoreThanTheNewAllotment() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        int cut = stepWithRunning(m, 700, 20, 20);
        assertTrue(cut < 0);
        int threads = 20 + cut;
        assertEquals(0, stepWithRunning(m, 700, threads, threads + 3), "still draining: wait");
        assertTrue(stepWithRunning(m, 700, threads, threads) < 0, "drained: the cut has settled");
    }

    @Test
    void withoutARunningCountACutStillWaitsTwoBlocks() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        assertTrue(stepWithRunning(m, 700, 20, Double.NaN) < 0);
        assertEquals(0, stepWithRunning(m, 700, 12, Double.NaN));
        assertEquals(0, stepWithRunning(m, 700, 12, Double.NaN));
        assertTrue(stepWithRunning(m, 700, 12, Double.NaN) < 0);
    }

    @Test
    void theFirstBlockAfterAStepIsNotWeighedWithTheBlockBeforeIt() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        for (int i = 0; i < 12; i++) {
            stepWithRunning(m, 340, 20, 20);
        }
        assertTrue(stepWithRunning(m, 900, 20, 20) < 0);
        assertEquals(0, stepWithRunning(m, 330, 10, 10), "330 alone, not 0.7 x 330 + 0.3 x 900");
    }

    @Test
    void aboveDCutsAreRoundedWithAtLeastOneThread() {
        int share35 = (int) Math.round(35 * aboveDCutShare(462));
        assertEquals(-Math.max(1, share35), step(CurvedPressureAdjuster.everyBlockAboveD(), 462, 35, Mode.NORMAL));
        assertEquals(-1, step(CurvedPressureAdjuster.everyBlockAboveD(), 452, 2, Mode.NORMAL),
                "always at least one thread");
    }

    @Test
    void theLatestLatencyIsSeventyPercentNewestAndThirtyPercentTheBlockBefore() {
        LatencyHistory h = new LatencyHistory();
        h.add(300, false);
        assertEquals(300, h.weightedLatest(), 1e-9, "one block: as it is");
        h.add(400, false);
        assertEquals(370, h.weightedLatest(), 1e-9);
        assertEquals(0.7 * 500 + 0.3 * 400, h.weightedWith(500), 1e-9, "a failing block weighs on the newest kept");
    }

    private int stepWithRunning(CurvedPressureAdjuster m, double latency, int n, double meanRunning) {
        return m.step(new PressureView(latency, BAND, false, ++block, Double.NaN, true, Mode.NORMAL, meanRunning), n);
    }

    @Test
    void theRunningThreadsAreSeventyPercentNewestAndThirtyPercentTheBlockBefore() {
        LatencyHistory h = new LatencyHistory();
        assertTrue(Double.isNaN(h.weightedRunning()));
        h.add(300, false, 20);
        assertEquals(20, h.weightedRunning(), 1e-9, "one block: as it is");
        h.add(300, false, 30);
        assertEquals(27, h.weightedRunning(), 1e-9);
        assertEquals(0.7 * 10 + 0.3 * 30, h.weightedRunningWith(10), 1e-9);
        h.add(300, false, Double.NaN);
        assertTrue(Double.isNaN(h.weightedRunning()), "not known for the newest block: the allotment decides");
    }

    @Test
    void anAboveDCutIsAShareOfTheThreadsThatRanPlusTheAllotmentNotRunning() {
        double share = aboveDCutShare(470);
        int limit = (int) Math.round(32 * aboveDCutLimit(470));
        int fromRunning = stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 470, 32, 23);
        assertEquals(-Math.min((int) Math.round((32 - 23) + 23 * share), limit), fromRunning);
        int fromAllotment = stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 470, 32, Double.NaN);
        assertEquals(-Math.min((int) Math.round(32 * share), limit), fromAllotment);
        assertTrue(fromRunning < fromAllotment, "a ramping pool is cut deeper: " + fromRunning + " " + fromAllotment);
    }

    @Test
    void whenEveryThreadRanTheCutIsTheSameAsBefore() {
        assertEquals(stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 600, 20, Double.NaN),
                stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 600, 20, 20));
        assertEquals(stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 600, 20, Double.NaN),
                stepWithRunning(CurvedPressureAdjuster.everyBlockAboveD(), 600, 20, 25),
                "never more than the allotment");
    }

    @Test
    void aFailingBlockKeepsAShareOfTheThreadsThatRan() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        int step = m.step(new PressureView(700, BAND, true, ++block, Double.NaN, true, Mode.NORMAL, 10), 30);
        assertEquals(-(30 - (int) Math.floor(10 * 350 / 700.0)), step);
    }

    @Test
    void growthStillStepsFromTheAllotment() {
        CurvedPressureAdjuster withRunning = CurvedPressureAdjuster.everyBlockAboveD();
        CurvedPressureAdjuster without = CurvedPressureAdjuster.everyBlockAboveD();
        for (int i = 0; i < 30; i++) {
            int a = stepWithRunning(withRunning, 150, 20, 8);
            int b = stepWithRunning(without, 150, 20, Double.NaN);
            assertEquals(b, a, "block " + i);
        }
    }

    @Test
    void aBlockJustOverDAfterOneAtTDoesNotCutAboveD() {
        CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
        for (int i = 0; i < 12; i++) {
            step(m, 330, 20, Mode.NORMAL);
        }
        step(m, 455, 20, Mode.NORMAL);
        assertTrue(!"cut:above-D".equals(m.rule()), "0.7 x 455 + 0.3 x 330 = 417.5 is below D 450");
    }

    @Test
    void aClearSpikeAboveDCutsInEveryMode() {
        for (Mode mode : Mode.values()) {
            CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
            for (int i = 0; i < 12; i++) {
                step(m, 330, 20, mode);
            }
            assertTrue(step(m, 520, 20, mode) < 0, "0.7 x 520 + 0.3 x 330 = 463 is above D: " + mode);
        }
    }

    private CurvedPressureAdjuster afterNoisyBlocks(CurvedPressureAdjuster m) {
        for (int i = 0; i < 12; i++) {
            assertEquals(0, step(m, i % 2 == 0 ? 370 : 330, 20, Mode.NORMAL), "block " + i);
        }
        return m;
    }

    @Test
    void sentinelHoldsOneBlockJustOverDWithinTheNoise() {
        assertTrue(step(afterNoisyBlocks(CurvedPressureAdjuster.everyBlockAboveD()), 520, 20, Mode.NORMAL) < 0,
                "reflex: 0.7 x 520 + 0.3 x 330 = 463 is above D");
        assertEquals(0, step(afterNoisyBlocks(CurvedPressureAdjuster.confirmedAboveD()), 520, 20, Mode.NORMAL),
                "sentinel: 463 is within D + noise 28.3");
    }

    @Test
    void sentinelCutsTheSecondBlockAboveDInARow() {
        CurvedPressureAdjuster m = afterNoisyBlocks(CurvedPressureAdjuster.confirmedAboveD());
        assertEquals(0, step(m, 520, 20, Mode.NORMAL));
        assertTrue(step(m, 520, 20, Mode.NORMAL) < 0, "the block before was above D too");
        assertEquals("cut:above-D", m.rule());
    }

    @Test
    void sentinelCutsASpikeBeyondDPlusTheNoiseAtOnce() {
        CurvedPressureAdjuster m = afterNoisyBlocks(CurvedPressureAdjuster.confirmedAboveD());
        assertTrue(step(m, 600, 20, Mode.NORMAL) < 0, "0.7 x 600 + 0.3 x 330 = 519 is beyond 478.3");
        assertEquals("cut:above-D", m.rule());
    }

    @Test
    void theNoiseBeforeTheNewestBlockLeavesTheNewestOut() {
        LatencyHistory h = new LatencyHistory();
        for (double latency : new double[] { 330, 370, 330, 370, 900 }) {
            h.add(latency, false);
        }
        assertEquals(Math.sqrt(40 * 40 / 2.0), h.noiseBeforeNewest(LatencyHistory.BLOCKS_KEPT), 1e-9);
        assertTrue(h.noise(LatencyHistory.BLOCKS_KEPT) > h.noiseBeforeNewest(LatencyHistory.BLOCKS_KEPT));
        assertEquals(370, h.blockBeforeNewest());
    }

    @Test
    void aLoneSpikeJustOverDIsWeighedWithTheBlockBefore() {
        for (Mode mode : Mode.values()) {
            CurvedPressureAdjuster m = CurvedPressureAdjuster.everyBlockAboveD();
            for (int i = 0; i < 12; i++) {
                step(m, 330, 20, mode);
            }
            int step = step(m, 480, 20, mode);
            assertTrue(!"cut:above-D".equals(m.rule()), "0.7 x 480 + 0.3 x 330 = 435 is below D: " + mode);
            assertTrue(step > -8, "smaller than the above-D cut a raw 480 gave (-8): " + step + " " + mode);
        }
    }
}
