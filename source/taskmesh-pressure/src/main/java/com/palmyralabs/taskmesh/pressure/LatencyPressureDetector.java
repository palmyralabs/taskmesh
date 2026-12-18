/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import com.palmyralabs.taskmesh.spi.pressure.BlockReadings;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;

public final class LatencyPressureDetector implements PressureDetector {

    static final int MIN_READINGS_TO_TRIM_SLOWEST = 20;

    private record Trimmed(double body, double tail, double p95) {
    }

    @Override
    public PressureBlock detect(BlockReadings readings) {
        if (readings == null || readings.readings() == 0) {
            return null;
        }
        Trimmed trimmed = trimSlowestReadings(readings);
        return new PressureBlock(readings.closedAtNanos(), readings.number(), readings.readings(), trimmed.body(),
                readings.averageOfAll(), trimmed.tail(), trimmed.p95(), readings.failures(), readings.errors(),
                readings.meanRunning(), readings.readingsPerSecond());
    }

    private static Trimmed trimSlowestReadings(BlockReadings readings) {
        int count = readings.readings();
        int timed = readings.timedReadings();
        int drop = count >= MIN_READINGS_TO_TRIM_SLOWEST ? Math.min(timed, Math.max(1, count / 100)) : 0;
        double average = (double) readings.latencySum() / count;
        if (drop == 0) {
            return new Trimmed(average, Double.NaN, Double.NaN);
        }
        int[] slowestSorted = readings.slowestSorted();
        int aboveP95 = timed - 1 - (int) Math.floor(0.95 * (timed - 1));
        double p95 = aboveP95 < slowestSorted.length ? slowestSorted[slowestSorted.length - 1 - aboveP95]
                : slowestSorted[0];
        drop = Math.min(drop, slowestSorted.length);
        long dropped = 0;
        for (int i = slowestSorted.length - drop; i < slowestSorted.length; i++) {
            dropped += slowestSorted[i];
        }
        double body = (double) (readings.latencySum() - dropped) / (count - drop);
        return new Trimmed(body, slowestSorted[slowestSorted.length - drop], p95);
    }
}
