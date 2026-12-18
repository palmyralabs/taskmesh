/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import com.palmyralabs.taskmesh.spi.pressure.PressureView;

record ModelReading(LatencyHistory history, double newest, int threads, double target, double limitD, double holdLow,
        double holdHigh, int settledBlocks, boolean belowR, PressureView view, double cutBase) {

    static final double LATENCY_AT_NO_LOAD_MS = 230;

    ModelReading(LatencyHistory history, double newest, int threads, double target, double limitD, double holdLow,
            double holdHigh, int settledBlocks, boolean belowR, PressureView view) {
        this(history, newest, threads, target, limitD, holdLow, holdHigh, settledBlocks, belowR, view, threads);
    }

    static double cutBase(int threads, double meanRunning) {
        if (Double.isNaN(meanRunning)) {
            return threads;
        }
        return Math.min(threads, Math.max(1, meanRunning));
    }

    double threadsNotRunning() {
        return threads - cutBase;
    }

    static double latencyAddedPerThread(double latency, double threads) {
        return Math.max(1e-6, (latency - Math.min(LATENCY_AT_NO_LOAD_MS, latency - 1)) / Math.max(1, threads));
    }
}
