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
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;
import com.palmyralabs.taskmesh.standard.CourtesyDetector;

class CourtesyTest {

    private static final PressureBand BAND = new PressureBand(250, 450, 40);
    private static final PressureBand UNCALIBRATED = new PressureBand(250, 450);
    private static final PressureBand TT = new PressureBand(293, 352, 28.291);

    private final List<UsageModeDetector.Block> history = new ArrayList<>();

    private Mode feed(CusSrDetector d, PressureBand band, double bodyMs, double docsPerSecond) {
        history.add(new UsageModeDetector.Block(bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond));
        return d.add(
                List.copyOf(
                        history.subList(Math.max(0, history.size() - LoadShareScore.OBSERVED_BLOCKS), history.size())),
                band, 1);
    }

    private Mode feed(CusSrDetector d, double bodyMs, double docsPerSecond) {
        return feed(d, BAND, bodyMs, docsPerSecond);
    }

    private CusSrDetector inCourtesy() {
        CusSrDetector d = new CusSrDetector();
        feed(d, 700, 8);
        feed(d, 700, 8);
        assertEquals(Mode.COURTESY, feed(d, 700, 8), "three blocks above the line");
        return d;
    }

    @Test
    void theLineIsTwiceTheToleratedSlowdown() {
        assertEquals(650, CourtesyDetector.courtesyLine(BAND));
        assertEquals(411, CourtesyDetector.courtesyLine(TT));
    }

    @Test
    void twoSlowBlocksOfThreeEnterCourtesy() {
        CusSrDetector d = new CusSrDetector();
        assertEquals(Mode.NORMAL, feed(d, 400, 20));
        assertEquals(Mode.NORMAL, feed(d, 700, 8), "one slow block: median still below the line");
        assertEquals(Mode.COURTESY, feed(d, 700, 8), "two of three above: the median is above");
    }

    @Test
    void aLoneSpikeIsNotCourtesy() {
        CusSrDetector d = new CusSrDetector();
        for (int i = 0; i < 30; i++) {
            assertEquals(Mode.NORMAL, feed(d, i % 3 == 0 ? 2000 : 400, 20), "block " + i);
        }
    }

    @Test
    void lightUsersAboveDButBelowTheLineStayNormal() {
        CusSrDetector d = new CusSrDetector();
        for (int i = 0; i < 30; i++) {
            assertTrue(feed(d, TT, 370, 6) != Mode.COURTESY, "370 ms on 293-352: light users, block " + i);
        }
    }

    @Test
    void heavyUsersOnTheTtBandEnterCourtesy() {
        CusSrDetector d = new CusSrDetector();
        feed(d, TT, 620, 3);
        feed(d, TT, 620, 3);
        assertEquals(Mode.COURTESY, feed(d, TT, 620, 3));
    }

    @Test
    void ourOwnRateDoesNotMatter() {
        CusSrDetector d = new CusSrDetector();
        feed(d, 700, 80);
        feed(d, 700, 80);
        assertEquals(Mode.COURTESY, feed(d, 700, 80), "latency alone decides");
    }

    @Test
    void threeBlocksAtOrBelowTheLineEndCourtesy() {
        CusSrDetector d = inCourtesy();
        assertEquals(Mode.COURTESY, feed(d, 600, 7));
        assertEquals(Mode.COURTESY, feed(d, 650, 7));
        assertEquals(Mode.NORMAL, feed(d, 500, 7));
    }

    @Test
    void aBlockAboveTheLineRestartsTheCount() {
        CusSrDetector d = inCourtesy();
        feed(d, 400, 7);
        feed(d, 400, 7);
        feed(d, 700, 7);
        feed(d, 400, 7);
        assertEquals(Mode.COURTESY, feed(d, 400, 7), "two, a break, two");
        assertEquals(Mode.NORMAL, feed(d, 400, 7));
    }

    @Test
    void latencyBetweenDAndTheLineKeepsCourtesyOnlyUntilThreeBlocks() {
        CusSrDetector d = inCourtesy();
        feed(d, 500, 7);
        feed(d, 500, 7);
        assertEquals(Mode.NORMAL, feed(d, 500, 7), "500 is above D but at or below the line");
    }

    @Test
    void courtesyComesStraightFromOverclock() {
        CusSrDetector d = new CusSrDetector();
        for (int i = 0; i < 60 && d.mode() != Mode.OVERCLOCK; i++) {
            feed(d, 260, 80);
        }
        assertEquals(Mode.OVERCLOCK, d.mode());
        feed(d, 900, 10);
        assertEquals(Mode.COURTESY, feed(d, 900, 10), "two blocks: the median of 260, 900, 900");
    }

    @Test
    void courtesyNeedsNoL0() {
        CusSrDetector d = new CusSrDetector();
        feed(d, UNCALIBRATED, 700, 8);
        feed(d, UNCALIBRATED, 700, 8);
        assertEquals(Mode.COURTESY, feed(d, UNCALIBRATED, 700, 8));
        assertTrue(Double.isNaN(d.l0()));
    }

    @Test
    void aBlockWithoutABodyIsNotCounted() {
        CusSrDetector d = new CusSrDetector();
        feed(d, 700, 8);
        feed(d, Double.NaN, Double.NaN);
        assertEquals(Mode.NORMAL, feed(d, 700, 8));
    }

    @Test
    void afterTheExitTheTestsStartAfresh() {
        CusSrDetector d = inCourtesy();
        feed(d, 300, 7);
        feed(d, 300, 7);
        assertEquals(Mode.NORMAL, feed(d, 300, 7));
        assertTrue(d.members().values().stream().allMatch(m -> m == Mode.NORMAL), "both reset: " + d.members());
        feed(d, 700, 8);
        assertEquals(Mode.COURTESY, feed(d, 700, 8), "users again: back after two blocks");
    }
}
