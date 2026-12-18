/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;
import com.palmyralabs.taskmesh.standard.CurvedPressureAdjuster;

class OverclockTest {

    private static final PressureBand BAND = new PressureBand(250, 450, 40);
    private static final PressureBand TT = new PressureBand(293, 352);

    private final List<UsageModeDetector.Block> history = new ArrayList<>();

    private Mode feed(CusSrDetector d, double bodyMs, double docsPerSecond, int nodes) {
        history.add(new UsageModeDetector.Block(bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond));
        return d.add(newest(), BAND, nodes);
    }

    private List<UsageModeDetector.Block> newest() {
        return List
                .copyOf(history.subList(Math.max(0, history.size() - LoadShareScore.OBSERVED_BLOCKS), history.size()));
    }

    private CusSrDetector inOverclock() {
        CusSrDetector d = new CusSrDetector();
        for (int i = 0; i < 60 && d.mode() != Mode.OVERCLOCK; i++) {
            feed(d, 260, 80, 1);
        }
        assertEquals(Mode.OVERCLOCK, d.mode(), "a fast, free source reads OVERCLOCK");
        return d;
    }

    @Test
    void overclockLiftsTToTheHigherOfFivePercentAndHalfwayToD() {
        CurvedPressureAdjuster m = PremiumAdjusters.reflex();
        assertEquals(350, m.target(BAND, Mode.NORMAL));
        assertEquals(350, m.target(BAND, Mode.COURTESY));
        assertEquals(400, m.target(BAND, Mode.OVERCLOCK), 1e-9, "halfway: 350 + 100 / 2");
        assertEquals(322.5 * 1.05, m.target(TT, Mode.OVERCLOCK), 1e-9, "5% above 322.5 beats 337.25");
        assertEquals(259, m.target(new PressureBand(250, 260), Mode.OVERCLOCK), 1e-9, "kept below D");
        assertEquals(322.5, m.target(TT, null));
    }

    @Test
    void overclockHoldsWhereNormalCuts() {
        CurvedPressureAdjuster normal = PremiumAdjusters.reflex();
        CurvedPressureAdjuster over = PremiumAdjusters.reflex();
        int cutN = 0;
        int cutO = 0;
        for (long b = 1; b <= 12; b++) {
            cutN += Math.min(0, normal.step(new PressureView(380, BAND, false, b, Double.NaN, true, Mode.NORMAL), 20));
            cutO += Math.min(0, over.step(new PressureView(380, BAND, false, b, Double.NaN, true, Mode.OVERCLOCK), 20));
        }
        assertTrue(cutN < 0, "NORMAL cuts above T: " + cutN);
        assertEquals(0, cutO, "OVERCLOCK holds below its lifted target");
    }

    @Test
    void overclockGrowsAtMostTheAfterBandShareEvenBelowR() {
        assertEquals(2, firstGrowth(Mode.OVERCLOCK), "OVERCLOCK: ceil(10 * 0.2)");
        assertTrue(firstGrowth(Mode.NORMAL) > 2, "NORMAL below R grows fast");
    }

    private static int firstGrowth(Mode mode) {
        CurvedPressureAdjuster m = PremiumAdjusters.reflex();
        for (long b = 1; b <= 12; b++) {
            int step = m.step(new PressureView(260, TT, false, b, Double.NaN, true, mode), 10);
            if (step != 0) {
                return step;
            }
        }
        return 0;
    }

    private Mode feedMinute(CusSrDetector d, double docsPerSecond, int nodes) {
        Mode mode = d.mode();
        for (int i = 0; i < OverclockThroughput.BLOCKS_PER_MINUTE; i++) {
            mode = feed(d, 400, docsPerSecond, nodes);
        }
        return mode;
    }

    @Test
    void lowThroughputEndsOverclockOnlyAfterTwoMinutes() {
        CusSrDetector d = inOverclock();
        for (int i = 1; i < 2 * OverclockThroughput.BLOCKS_PER_MINUTE; i++) {
            assertEquals(Mode.OVERCLOCK, feed(d, 400, 30, 1), "block " + i + " of the first two minutes");
        }
        assertEquals(Mode.NORMAL, feed(d, 400, 30, 1), "two minutes at 30 docs/s against l0 40");
    }

    @Test
    void aRisingLatestMinuteKeepsOverclock() {
        CusSrDetector d = inOverclock();
        feedMinute(d, 30, 1);
        assertEquals(Mode.OVERCLOCK, feedMinute(d, 50, 1), "0.6 x 50 + 0.4 x 30 = 42 > 40");
    }

    @Test
    void aFallingLatestMinuteEndsOverclock() {
        CusSrDetector d = inOverclock();
        feedMinute(d, 50, 1);
        assertEquals(Mode.NORMAL, feedMinute(d, 30, 1), "0.6 x 30 + 0.4 x 50 = 38 <= 40");
    }

    @Test
    void shortDipsBelowL0DoNotEndOverclock() {
        CusSrDetector d = inOverclock();
        for (int i = 0; i < 60; i++) {
            double rate = i % 4 == 3 ? 50 : 39;
            assertEquals(Mode.OVERCLOCK, feed(d, 400, rate, 1), "block " + i + ": mean 41.75 > 40");
        }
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
        feed(d, 460, 90, 1);
        feed(d, 460, 90, 1);
        feed(d, 400, 90, 1);
        feed(d, 460, 90, 1);
        feed(d, 460, 90, 1);
        assertEquals(Mode.OVERCLOCK, d.mode(), "two, a break, two");
        assertEquals(Mode.NORMAL, feed(d, 460, 90, 1), "the third in a row");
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
        for (int i = 0; i < 3 * OverclockThroughput.BLOCKS_PER_MINUTE; i++) {
            assertEquals(Mode.OVERCLOCK, feed(d, 400, 30, 2), "30 is above 40 / 2");
        }
    }

    @Test
    void overclockDoesNotRaiseTheObservedL0() {
        PressureBand open = new PressureBand(250, 450);
        CusSrDetector d = new CusSrDetector();
        for (int i = 0; i < 6; i++) {
            history.add(new UsageModeDetector.Block(340, Double.NaN, Double.NaN, 100, 5, 40));
            d.add(newest(), open, 1);
        }
        assertEquals(40, d.l0());
        for (int i = 0; i < 60 && d.mode() != Mode.OVERCLOCK; i++) {
            history.add(new UsageModeDetector.Block(260, Double.NaN, Double.NaN, 100, 5, 80));
            d.add(newest(), open, 1);
        }
        assertEquals(Mode.OVERCLOCK, d.mode());
        double atEntry = d.l0();
        for (int i = 0; i < 10; i++) {
            history.add(new UsageModeDetector.Block(300, Double.NaN, Double.NaN, 100, 5, 90));
            d.add(newest(), open, 1);
        }
        assertEquals(atEntry, d.l0(), "not raised in OVERCLOCK");
        for (int i = 0; i < 5; i++) {
            history.add(new UsageModeDetector.Block(300, Double.NaN, Double.NaN, 100, 5, atEntry + 5));
            assertEquals(Mode.OVERCLOCK, d.add(newest(), open, 1));
        }
    }
}
