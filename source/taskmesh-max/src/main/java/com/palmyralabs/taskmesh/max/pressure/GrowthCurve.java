package com.palmyralabs.taskmesh.max.pressure;

import java.util.function.DoubleUnaryOperator;

final class GrowthCurve {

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

    Step decide(ModelReading reading, TailGuard tail) {
        if (mustHold(reading)) {
            return Step.HOLD;
        }
        return reading.belowR() ? fastGrowth(reading, tail) : steadyGrowth(reading, tail);
    }

    private static boolean mustHold(ModelReading reading) {
        return !everyAllottedThreadRan(reading) || !calmEnoughToGrow(reading);
    }

    private static boolean everyAllottedThreadRan(ModelReading reading) {
        return reading.view().saturated();
    }

    private static int growthBlocks(ModelReading reading) {
        return reading.belowR() ? GROWTH_BLOCKS_BELOW_R : GROWTH_BLOCKS_FROM_R;
    }

    private static boolean calmEnoughToGrow(ModelReading reading) {
        int growthBlocks = growthBlocks(reading);
        LatencyHistory history = reading.history();
        if (history.size() < growthBlocks || reading.settledBlocks() < FRESH_BLOCKS_BEFORE_GROWTH) {
            return false;
        }
        if (history.max(Math.min(reading.settledBlocks(), growthBlocks)) >= reading.target()) {
            return false;
        }
        return history.mean(growthBlocks) < reading.target() * (1 - GROWTH_STOPS_BELOW_TARGET_SHARE);
    }

    private Step fastGrowth(ModelReading reading, TailGuard tail) {
        double share = growthShare(reading, GROWTH_BLOCKS_BELOW_R);
        double older = olderBlocksFactor(reading.history(), reading.view().band().low(), reading.target());
        lastShare = share;
        return grow(reading, tail, share, older);
    }

    private Step steadyGrowth(ModelReading reading, TailGuard tail) {
        double share = growthShare(reading, GROWTH_BLOCKS_FROM_R);
        lastShare = share;
        if (reading.view().mode() == UsageModeDetector.Mode.COURTESY) {
            share *= COURTESY_GROWTH_FACTOR;
        }
        return grow(reading, tail, share, 1);
    }

    private static Step grow(ModelReading reading, TailGuard tail, double share, double older) {
        int threads = reading.threads();
        int room = roomBelowHoldTop(reading);
        if (room <= 0) {
            return Step.HOLD;
        }
        int growth = Math.min(Math.max(1, (int) Math.ceil(threads * share * older)), room);
        growth = tail.limitGrowth(reading.history(), growth, threads);
        return Step.of(Math.max(0, growth), "grow");
    }

    private static int roomBelowHoldTop(ModelReading reading) {
        double perThread = ModelReading.latencyAddedPerThread(reading.newest(), reading.threads());
        return (int) Math.min(Integer.MAX_VALUE, Math.floor((reading.holdHigh() - reading.newest()) / perThread));
    }

    private double growthShare(ModelReading reading, int blocks) {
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

    private static boolean alreadyAboveLoneNodeRate(ModelReading reading) {
        return reading.view().mode() == UsageModeDetector.Mode.OVERCLOCK;
    }

    private static double olderBlocksFactor(LatencyHistory history, double r, double target) {
        double olderMean = history.meanOfOlder(GROWTH_BLOCKS_BELOW_R, OLDEST_BLOCK_FOR_OLDER_FACTOR);
        if (Double.isNaN(olderMean) || target <= r) {
            return 1;
        }
        double loadBefore = Math.max(0, Math.min(1, (olderMean - r) / (target - r)));
        return 1 - (1 - SMALLEST_OLDER_BLOCKS_FACTOR) * OLDER_BLOCKS.applyAsDouble(loadBefore);
    }
}
