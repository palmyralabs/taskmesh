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

class CurveGrowthTest {

    private static final PressureBand BAND = new PressureBand(250, 450);
    private static final double TARGET = 350;

    private static LatencyHistory history(double... latencies) {
        LatencyHistory history = new LatencyHistory();
        for (double latency : latencies) {
            history.add(latency, false);
        }
        return history;
    }

    private static ModelReading reading(LatencyHistory history, int threads) {
        double newest = history.newest();
        PressureView view = new PressureView(newest, BAND, false, 1, Double.NaN, true, Mode.NORMAL);
        return new ModelReading(history, newest, threads, TARGET, BAND.high(), TARGET * 0.95, TARGET * 1.05, 9,
                newest < BAND.low(), view);
    }

    @Test
    void noRoomBelowTheHoldTopHolds() {
        LatencyHistory h = history(300, 300, 300, 300, 300, 300, 300, 300, 345);
        Step step = new CurveGrowth().decide(reading(h, 2), new TailGuard());
        assertEquals(Step.HOLD, step, "one more of 2 threads at 345 ms would pass 367.5 ms");
    }

    @Test
    void roomComesFromTheLatencyEachThreadAdds() {
        LatencyHistory h = history(300, 300, 300, 300, 300, 300, 300, 300, 320);
        Step step = new CurveGrowth().decide(reading(h, 4), new TailGuard());
        assertTrue(step.threads() >= 1 && step.threads() <= 2, "room 2 at 22.5 ms a thread: " + step.threads());
    }

    @Test
    void theCapAfterReachingTheBandStaysWhileLatencyIsAboveR() {
        CurveGrowth growth = new CurveGrowth();
        growth.noteWhereLatencyIs(reading(history(340), 10));
        LatencyHistory recovering = history(260, 260, 260, 260, 260, 260, 260, 260, 260);
        growth.noteWhereLatencyIs(reading(recovering, 10));
        growth.decide(reading(recovering, 10), new TailGuard());
        assertTrue(growth.lastShare() <= GrowthSteps.GROWTH_SHARE_AFTER_REACHING_BAND, "" + growth.lastShare());
    }

    @Test
    void latencyBelowRClearsTheCapSoARecoveryGrowsFast() {
        CurveGrowth growth = new CurveGrowth();
        growth.noteWhereLatencyIs(reading(history(340), 10));
        LatencyHistory recovered = history(150, 150, 150, 150, 150, 150, 150, 150, 150);
        growth.noteWhereLatencyIs(reading(recovered, 10));
        growth.decide(reading(recovered, 10), new TailGuard());
        assertTrue(growth.lastShare() > GrowthSteps.GROWTH_SHARE_AFTER_REACHING_BAND, "" + growth.lastShare());
    }
}
