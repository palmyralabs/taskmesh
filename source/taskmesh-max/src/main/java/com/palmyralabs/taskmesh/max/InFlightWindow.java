/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
final class InFlightWindow {

    static final double LOW_HORIZON_SECONDS = 10.0;
    static final double HIGH_FACTOR = 4.0;
    static final int MIN_LOW_ROWS = 64;
    static final int MAX_HIGH_ROWS = 100_000;

    static final double INITIAL_WIDENING = 1.6;
    static final double MIN_WIDENING = 1.0;
    static final double MAX_WIDENING = 8.0;

    private static final double GAP_SMOOTHING = 0.2;
    private static final double STARVED_NUDGE = 0.15;
    private static final double VOLATILITY_FACTOR = 0.25;

    private final int floorRows;
    private final int ceilingRows;
    private final double intervalSeconds;
    private final String nodeId;

    private double widening = INITIAL_WIDENING;
    private double rateA = -1;
    private double rateB = -1;
    private long lastLevel = -1;
    private int lastPromoted;
    private long lastNanos;
    private int low;
    private int high;

    private int cyclesSinceRefill;
    private double refillGap = INITIAL_WIDENING;
    private double gapVolatility;
    private double previousGap = -1;
    private double loggedWidening = INITIAL_WIDENING;

    InFlightWindow(long promotionIntervalSeconds, int regularQueueCapacity, String nodeId) {
        this.floorRows = Math.max(MIN_LOW_ROWS, 2 * regularQueueCapacity);
        this.ceilingRows = Math.max(this.floorRows, MAX_HIGH_ROWS);
        this.intervalSeconds = Math.max(1, promotionIntervalSeconds);
        this.nodeId = nodeId;
        this.low = this.floorRows;
        this.high = coldHigh();
    }

    void observe(long level, long nanoTime) {
        boolean warm = rateA >= 0 && rateB >= 0;
        if (lastLevel >= 0) {
            double elapsed = (nanoTime - lastNanos) / 1_000_000_000.0;
            if (elapsed >= 0.001) {
                double consumed = Math.max(0, lastLevel + lastPromoted - level);
                pushRate(consumed / elapsed);
            }
        }
        if (warm && level < low) {
            cyclesSinceRefill++;
        }
        lastLevel = level;
        lastPromoted = 0;
        lastNanos = nanoTime;

        if (warm) {
            adaptWidening(level);
        }

        if (!warm) {
            low = floorRows;
            high = coldHigh();
            return;
        }
        double rate = 0.5 * (rateA + rateB);
        int previousHigh = high;
        low = clamp(rate * LOW_HORIZON_SECONDS * widening);
        high = (int) Math.min(ceilingRows, Math.max(low, Math.round(low * HIGH_FACTOR)));
        long maxHigh = Math.min(ceilingRows, Math.max(coldHigh(), 2L * Math.max(1, previousHigh)));
        if (high > maxHigh) {
            high = (int) maxHigh;
            low = Math.max(floorRows, Math.min(low, (int) Math.round(high / HIGH_FACTOR)));
        }
    }

    double highSeconds() {
        return LOW_HORIZON_SECONDS * HIGH_FACTOR * widening;
    }

    private int coldHigh() {
        return (int) Math.min(ceilingRows, Math.round(floorRows * HIGH_FACTOR));
    }

    void promoted(int rows) {
        lastPromoted += rows;
        if (rows > 0) {
            double gap = Math.max(1, cyclesSinceRefill);
            if (previousGap >= 0) {
                gapVolatility = (1 - GAP_SMOOTHING) * gapVolatility + GAP_SMOOTHING * Math.abs(gap - previousGap);
            }
            previousGap = gap;
            refillGap = (1 - GAP_SMOOTHING) * refillGap + GAP_SMOOTHING * gap;
            cyclesSinceRefill = 0;
        }
    }

    private void adaptWidening(long level) {
        double target = refillGap + VOLATILITY_FACTOR * gapVolatility;
        if (level <= 0) {
            target = Math.max(target, widening * (1 + STARVED_NUDGE) / (1 - STARVED_NUDGE));
        }
        double next = Math.max(MIN_WIDENING, Math.min(MAX_WIDENING, target));
        widening = 0.85 * widening + 0.15 * next;

        if (widening >= loggedWidening * 1.5 || widening * 1.5 <= loggedWidening) {
            log.debug("in-flight widening {} -> {} on node {} (level {}, refill gap {} cycles, window {}..{})",
                    String.format("%.2f", loggedWidening), String.format("%.2f", widening), nodeId, level,
                    String.format("%.1f", refillGap), low, high);
            loggedWidening = widening;
        }
    }

    private void pushRate(double rate) {
        rateB = rateA;
        rateA = rate;
    }

    private int clamp(double rows) {
        return (int) Math.max(floorRows, Math.min(ceilingRows, Math.round(rows)));
    }

    int low() {
        return low;
    }

    int high() {
        return high;
    }

    double widening() {
        return widening;
    }
}
