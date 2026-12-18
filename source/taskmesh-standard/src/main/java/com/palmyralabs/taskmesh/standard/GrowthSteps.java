/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import java.util.function.DoubleUnaryOperator;

import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

final class GrowthSteps {

    static final Curve GROWTH_CURVE = new Curve("log", 1, 8);
    static final double LARGEST_GROWTH_SHARE = 0.7;
    static final double SMALLEST_GROWTH_SHARE = 0.02;
    static final double GROWTH_SHARE_AFTER_REACHING_BAND = 0.2;
    static final int GROWTH_BLOCKS_BELOW_R = 3;
    static final int GROWTH_BLOCKS_FROM_R = 9;
    static final int FRESH_BLOCKS_BEFORE_GROWTH = 2;
    static final double GROWTH_STOPS_BELOW_TARGET_SHARE = 0.05;
    static final Curve OLDER_BLOCKS_CURVE = new Curve("sin", 0, Math.PI / 2);
    static final double SMALLEST_OLDER_BLOCKS_FACTOR = 0.25;
    static final int OLDEST_BLOCK_FOR_OLDER_FACTOR = 9;
    static final double COURTESY_GROWTH_FACTOR = 0.5;

    private static final DoubleUnaryOperator GROWTH = GROWTH_CURVE.normalised();
    private static final DoubleUnaryOperator OLDER_BLOCKS = OLDER_BLOCKS_CURVE.normalised();

    private boolean reachedHoldBand;
    private double lastShare;

    void noteWhereLatencyIs(ModelReading reading) {
        if (reading.newest() >= reading.holdLow()) {
            reachedHoldBand = true;
        } else if (reading.newest() < reading.view().band().low()) {
            reachedHoldBand = false;
        }
    }

    double lastShare() {
        return lastShare;
    }

    void lastShare(double share) {
        lastShare = share;
    }

    double share(ModelReading reading, int blocks) {
        double level = reading.history().mean(blocks);
        double noLoad = Math.min(ModelReading.LATENCY_AT_NO_LOAD_MS, reading.holdLow() - 1);
        double distanceBelowBand = Math.max(0, (reading.holdLow() - level) / (reading.holdLow() - noLoad));
        double share = SMALLEST_GROWTH_SHARE
                + (LARGEST_GROWTH_SHARE - SMALLEST_GROWTH_SHARE) * GROWTH.applyAsDouble(distanceBelowBand);
        if (reachedHoldBand || alreadyAboveLoneNodeRate(reading)) {
            share = Math.min(share, GROWTH_SHARE_AFTER_REACHING_BAND);
        }
        return share;
    }

    static boolean everyAllottedThreadRan(ModelReading reading) {
        return reading.view().saturated();
    }

    static int growthBlocks(ModelReading reading) {
        return reading.belowR() ? GROWTH_BLOCKS_BELOW_R : GROWTH_BLOCKS_FROM_R;
    }

    static boolean inCourtesy(ModelReading reading) {
        return reading.view().mode() == UsageModeDetector.Mode.COURTESY;
    }

    static double olderBlocksFactor(ModelReading reading) {
        LatencyHistory history = reading.history();
        double r = reading.view().band().low();
        double target = reading.target();
        double olderMean = history.meanOfOlder(GROWTH_BLOCKS_BELOW_R, OLDEST_BLOCK_FOR_OLDER_FACTOR);
        if (Double.isNaN(olderMean) || target <= r) {
            return 1;
        }
        double loadBefore = Math.max(0, Math.min(1, (olderMean - r) / (target - r)));
        return 1 - (1 - SMALLEST_OLDER_BLOCKS_FACTOR) * OLDER_BLOCKS.applyAsDouble(loadBefore);
    }

    static int alongCurve(int threads, double share, double older) {
        return Math.max(1, (int) Math.ceil(threads * share * older));
    }

    static Step limited(ModelReading reading, TailGuard tail, int wanted, String rule) {
        int room = roomBelowHoldTop(reading);
        if (room <= 0) {
            return Step.HOLD;
        }
        int growth = tail.limitGrowth(reading.history(), Math.min(wanted, room), reading.threads());
        return Step.of(Math.max(0, growth), rule);
    }

    private static int roomBelowHoldTop(ModelReading reading) {
        double perThread = ModelReading.latencyAddedPerThread(reading.newest(), reading.threads());
        return (int) Math.min(Integer.MAX_VALUE, Math.floor((reading.holdHigh() - reading.newest()) / perThread));
    }

    private static boolean alreadyAboveLoneNodeRate(ModelReading reading) {
        return reading.view().mode() == UsageModeDetector.Mode.OVERCLOCK;
    }
}
