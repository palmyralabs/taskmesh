/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.pressure;

public record PressureBlock(long closedAtNanos, int number, int readings, double body, double averageOfAll, double tail,
        double p95, int failures, int errors, double meanRunning, double readingsPerSecond) {

    public double failureShare() {
        return readings == 0 ? 0 : (double) failures / readings;
    }
}
