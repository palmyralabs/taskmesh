/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.pressure;

import java.util.Arrays;

public record BlockReadings(long closedAtNanos, int number, int readings, int timedReadings, long latencySum,
        int failures, int errors, int[] slowestSorted, double meanRunning, double readingsPerSecond) {

    public BlockReadings {
        slowestSorted = slowestSorted == null ? new int[0] : Arrays.copyOf(slowestSorted, slowestSorted.length);
    }

    @Override
    public int[] slowestSorted() {
        return Arrays.copyOf(slowestSorted, slowestSorted.length);
    }

    public double averageOfAll() {
        return readings == 0 ? Double.NaN : (double) latencySum / readings;
    }
}
