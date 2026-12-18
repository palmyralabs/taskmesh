/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.pressure;

import com.palmyralabs.taskmesh.api.PressureBand;

public record PressureView(double newest, PressureBand band, boolean failing, long block, double tail,
        boolean saturated, UsageModeDetector.Mode mode, double meanRunning, double readingsPerSecond, double l0PerNode,
        int liveNodes) {

    public PressureView(double newest, PressureBand band, boolean failing, long block, double tail, boolean saturated,
            UsageModeDetector.Mode mode, double meanRunning, double readingsPerSecond) {
        this(newest, band, failing, block, tail, saturated, mode, meanRunning, readingsPerSecond, Double.NaN, 1);
    }

    public PressureView(double newest, PressureBand band, boolean failing, long block, double tail, boolean saturated,
            UsageModeDetector.Mode mode, double meanRunning) {
        this(newest, band, failing, block, tail, saturated, mode, meanRunning, Double.NaN);
    }

    public PressureView(double newest, PressureBand band, boolean failing, long block, double tail, boolean saturated,
            UsageModeDetector.Mode mode) {
        this(newest, band, failing, block, tail, saturated, mode, Double.NaN, Double.NaN);
    }

    public PressureView(double newest, PressureBand band, boolean failing, long block) {
        this(newest, band, failing, block, Double.NaN, true, null, Double.NaN, Double.NaN);
    }
}
