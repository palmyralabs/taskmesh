/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.basic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

class StepperAdjusterTest {

    private static final PressureBand BAND = new PressureBand(250, 450);

    private final StepperAdjuster stepper = new StepperAdjuster();
    private long block;

    private int step(double latency, int threads, Mode mode, boolean saturated) {
        block++;
        return stepper.step(new PressureView(latency, BAND, false, block, Double.NaN, saturated, mode), threads);
    }

    private int step(double latency, int threads) {
        return step(latency, threads, Mode.NORMAL, true);
    }

    @Test
    void aBlockAboveDCutsAQuarter() {
        assertEquals(-5, step(500, 20));
        assertEquals("cut:above-D", stepper.rule());
    }

    @Test
    void aCutIsAtLeastOneThread() {
        assertEquals(-1, step(500, 1));
    }

    @Test
    void afterACutTwoBlocksSettle() {
        assertEquals(-5, step(500, 20));
        assertEquals(0, step(500, 15));
        assertEquals(0, step(500, 15));
        assertEquals(-4, step(500, 15));
    }

    @Test
    void twoCalmBlocksGrowOne() {
        assertEquals(0, step(300, 10));
        assertEquals(1, step(300, 10));
        assertEquals("grow", stepper.rule());
        assertEquals(0, step(300, 11));
        assertEquals(1, step(300, 11));
    }

    @Test
    void latencyJustBelowDHolds() {
        for (int i = 0; i < 10; i++) {
            assertEquals(0, step(420, 10), "420 is within 10% of D, block " + i);
        }
    }

    @Test
    void anUnsaturatedPoolDoesNotGrow() {
        for (int i = 0; i < 10; i++) {
            assertEquals(0, step(300, 10, Mode.NORMAL, false));
        }
    }

    @Test
    void courtesyGrowsAfterFourBlocksBelowEightyPercent() {
        for (int i = 0; i < 10; i++) {
            assertEquals(0, step(380, 10, Mode.COURTESY, true), "380 is above 0.8 x D, block " + i);
        }
        assertEquals(0, step(300, 10, Mode.COURTESY, true));
        assertEquals(0, step(300, 10, Mode.COURTESY, true));
        assertEquals(0, step(300, 10, Mode.COURTESY, true));
        assertEquals(1, step(300, 10, Mode.COURTESY, true));
    }

    @Test
    void courtesyCutsTheSame() {
        assertEquals(-5, step(500, 20, Mode.COURTESY, true));
    }

    @Test
    void aFailingViewCutsAtOnce() {
        assertEquals(-5, stepper.step(new PressureView(450, BAND, true, 0), 20));
        assertEquals("failing", stepper.rule());
    }

    @Test
    void theSameBlockIsReadOnce() {
        PressureView above = new PressureView(500, BAND, false, 7, Double.NaN, true, Mode.NORMAL);
        assertEquals(-5, stepper.step(above, 20));
        assertEquals(0, stepper.step(above, 15));
    }

    @Test
    void theTargetIsD() {
        assertEquals(450, stepper.target(BAND, Mode.NORMAL));
        assertEquals(450, stepper.target(BAND, Mode.COURTESY));
    }
}
