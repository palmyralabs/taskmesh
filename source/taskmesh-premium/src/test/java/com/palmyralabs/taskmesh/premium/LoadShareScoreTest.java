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

class LoadShareScoreTest {

    private static final PressureBand UNCALIBRATED = new PressureBand(250, 450);
    private static final PressureBand CALIBRATED = new PressureBand(250, 450, 240);
    private static final int SIX = LoadShareScore.OBSERVED_BLOCKS;

    private static UsageModeDetector.Block block(double bodyMs, double docsPerSecond) {
        return new UsageModeDetector.Block(bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond);
    }

    private static List<UsageModeDetector.Block> blocks(double... bodyAndRate) {
        List<UsageModeDetector.Block> out = new ArrayList<>();
        for (int i = 0; i < bodyAndRate.length; i += 2) {
            out.add(block(bodyAndRate[i], bodyAndRate[i + 1]));
        }
        return out;
    }

    private static List<UsageModeDetector.Block> same(int count, double bodyMs, double docsPerSecond) {
        List<UsageModeDetector.Block> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(block(bodyMs, docsPerSecond));
        }
        return out;
    }

    private static List<UsageModeDetector.Block> newest(List<UsageModeDetector.Block> history) {
        return List.copyOf(history.subList(Math.max(0, history.size() - SIX), history.size()));
    }

    @Test
    void observedL0LooksAtSixBlocks() {
        assertEquals(6, LoadShareScore.OBSERVED_BLOCKS);
    }

    @Test
    void noL0UntilSixBlocksAtOrBelowT() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX - 1, 300, 30), UNCALIBRATED, 1, false);
        assertTrue(Double.isNaN(s.l0()));
        assertEquals(LoadShareScore.Source.NONE, s.source());
        assertTrue(Double.isNaN(s.of(300, 30, UNCALIBRATED)));
    }

    @Test
    void observedIsTheLowestOfSixBlocksAtOrBelowT() {
        LoadShareScore s = new LoadShareScore();
        s.update(blocks(300, 45, 320, 45, 350, 32, 300, 30, 310, 60, 320, 45), UNCALIBRATED, 1, false);
        assertEquals(30, s.l0());
        assertEquals(LoadShareScore.Source.OBSERVED, s.source());
    }

    @Test
    void aFastStretchShorterThanSixBlocksDoesNotSetTheL0() {
        LoadShareScore s = new LoadShareScore();
        s.update(blocks(300, 30, 300, 30, 300, 30, 300, 90, 300, 90, 300, 90), UNCALIBRATED, 1, false);
        assertEquals(30, s.l0(), "three fast blocks are not enough");
    }

    @Test
    void aBlockAboveTKeepsTheObservedL0() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX, 300, 30), UNCALIBRATED, 1, false);
        List<UsageModeDetector.Block> oneAboveT = same(SIX - 1, 300, 50);
        oneAboveT.add(block(351, 50));
        s.update(oneAboveT, UNCALIBRATED, 1, false);
        assertEquals(30, s.l0());
        s.update(same(SIX, 300, 50), UNCALIBRATED, 1, false);
        assertEquals(50, s.l0());
    }

    @Test
    void observedIsNeverLowered() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX, 300, 30), UNCALIBRATED, 1, false);
        s.update(same(SIX, 300, 10), UNCALIBRATED, 1, false);
        assertEquals(30, s.l0());
    }

    @Test
    void calibratedWinsOnASingleNodeAndObservedIsNotComputed() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX, 300, 30), CALIBRATED, 1, false);
        assertEquals(240, s.l0());
        assertEquals(LoadShareScore.Source.CALIBRATED, s.source());
        assertEquals(0, s.observed());
    }

    @Test
    void multiNodeSharesTheCalibratedL0() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX, 300, 30), CALIBRATED, 2, false);
        assertEquals(120, s.l0());
        assertEquals(LoadShareScore.Source.CALIBRATED_SHARED, s.source());
    }

    @Test
    void multiNodeWithoutCalibrationHasNoL0AndKeepsTheObservedOne() {
        LoadShareScore s = new LoadShareScore();
        s.update(same(SIX, 300, 30), UNCALIBRATED, 1, false);
        s.update(same(SIX, 300, 90), UNCALIBRATED, 2, false);
        assertTrue(Double.isNaN(s.l0()));
        assertEquals(LoadShareScore.Source.NONE, s.source());
        assertEquals(30, s.observed());
        s.update(same(SIX, 400, 5), UNCALIBRATED, 1, false);
        assertEquals(30, s.l0());
        assertEquals(LoadShareScore.Source.OBSERVED, s.source());
    }

    @Test
    void scoreUsesDocumentsPerSecond() {
        LoadShareScore s = new LoadShareScore();
        s.update(blocks(350, 240), CALIBRATED, 1, false);
        assertEquals(1 - 120.0 / 240, s.of(350, 120, CALIBRATED), 1e-9);
    }

    @Test
    void detectorLearnsTheL0AndReadsCourtesyOnLatency() {
        CusSrDetector d = new CusSrDetector();
        List<UsageModeDetector.Block> history = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            history.add(block(350, 40));
            d.add(newest(history), UNCALIBRATED, 1);
        }
        assertTrue(d.mode() != UsageModeDetector.Mode.COURTESY);
        assertEquals(40, d.l0());
        for (int i = 0; i < 3; i++) {
            history.add(block(700, 12));
            d.add(newest(history), UNCALIBRATED, 1);
        }
        assertEquals(UsageModeDetector.Mode.COURTESY, d.mode());
        assertEquals("OBSERVED", d.l0Source());
    }

    @Test
    void losingTheL0KeepsCourtesy() {
        CusSrDetector d = new CusSrDetector();
        List<UsageModeDetector.Block> history = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            history.add(block(350, 40));
            d.add(newest(history), UNCALIBRATED, 1);
        }
        for (int i = 0; i < 3; i++) {
            history.add(block(700, 12));
            d.add(newest(history), UNCALIBRATED, 1);
        }
        assertEquals(UsageModeDetector.Mode.COURTESY, d.mode());
        history.add(block(700, 12));
        d.add(newest(history), UNCALIBRATED, 2);
        assertEquals(UsageModeDetector.Mode.COURTESY, d.mode(), "COURTESY is read on latency, not on l0");
        assertEquals("NONE", d.l0Source());
    }
}
