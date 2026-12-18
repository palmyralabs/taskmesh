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

final class DropCurve {

    static final double SMALLEST_ABOVE_D_CUT_SHARE = 0.10;
    static final double LARGEST_ABOVE_D_CUT_SHARE = 0.50;
    static final double SMALLEST_ABOVE_D_CUT_LIMIT = 0.15;
    static final double LARGEST_ABOVE_D_CUT_LIMIT = 0.65;
    static final double EXCESS_OVER_TARGET_FOR_LARGEST_CUT = 0.5;
    static final double RUNNING_ABOVE_THREADS_WHILE_DRAINING = 0.5;
    private static final DoubleUnaryOperator ABOVE_D_CUT = new Curve("sin", 0, Math.PI / 2).mirrored();
    static final double NOISE_MULTIPLE_FOR_ONE_BLOCK_CUT = 1.5;
    static final double EXCESS_SUM_FOR_A_CUT_SHARE_OF_TARGET = 0.2;
    static final double NOISE_MULTIPLE_FOR_ONE_BLOCK_ABOVE_D = 1.0;
    static final boolean EVERY_BLOCK_ABOVE_D = false;
    static final boolean CONFIRMED_ABOVE_D = true;

    private final ThreadRate threadRate;
    private final boolean confirmAboveD;

    DropCurve(ThreadRate threadRate, boolean confirmAboveD) {
        this.threadRate = threadRate;
        this.confirmAboveD = confirmAboveD;
    }

    Step fastCutForFailing(int threads, double cutBase, double target, double newest) {
        int keep = (int) Math.floor(cutBase * target / Math.max(newest, 1));
        return Step.of(-Math.max(1, threads - keep), "failing");
    }

    Step decide(ModelReading reading) {
        LatencyHistory.Excursion excursion = excursionAboveHoldBand(reading);
        if (!latencyStaysAboveHoldBand(reading, excursion)) {
            return Step.CARRY_ON;
        }
        if (latencyAboveD(reading)) {
            return aboveDConfirmed(reading) ? fastCutAboveD(reading) : Step.HOLD;
        }
        if (latencyClearlyAboveNoise(reading)) {
            return fastCutForOneBlock(reading);
        }
        return cutToTarget(reading, "cut:sustained", excursion.mean());
    }

    static LatencyHistory.Excursion excursionAboveHoldBand(ModelReading reading) {
        return reading.history().excursionAbove(reading.holdHigh(), reading.settledBlocks());
    }

    private static boolean latencyStaysAboveHoldBand(ModelReading reading, LatencyHistory.Excursion excursion) {
        return excursion.sum() > EXCESS_SUM_FOR_A_CUT_SHARE_OF_TARGET * reading.target();
    }

    private static boolean latencyAboveD(ModelReading reading) {
        return reading.settledBlocks() >= 1 && reading.newest() > reading.limitD();
    }

    private boolean aboveDConfirmed(ModelReading reading) {
        return !confirmAboveD || aboveDBeyondNoise(reading) || blockBeforeAlsoAboveD(reading);
    }

    private static boolean aboveDBeyondNoise(ModelReading reading) {
        double noise = reading.history().noiseBeforeNewest(LatencyHistory.BLOCKS_KEPT);
        return reading.newest() > reading.limitD() + NOISE_MULTIPLE_FOR_ONE_BLOCK_ABOVE_D * noise;
    }

    private static boolean blockBeforeAlsoAboveD(ModelReading reading) {
        return reading.history().blockBeforeNewest() > reading.limitD();
    }

    private Step fastCutAboveD(ModelReading reading) {
        double rise = aboveDCurve(reading);
        int cut = cutOf(reading, between(SMALLEST_ABOVE_D_CUT_SHARE, LARGEST_ABOVE_D_CUT_SHARE, rise));
        int limit = (int) Math
                .round(reading.threads() * between(SMALLEST_ABOVE_D_CUT_LIMIT, LARGEST_ABOVE_D_CUT_LIMIT, rise));
        int downToFloor = stillDraining(reading) ? reading.threads() - threadsTheSourceCarriesAtTarget(reading)
                : Integer.MAX_VALUE;
        int allowed = Math.min(cut, Math.min(Math.max(1, limit), downToFloor));
        return allowed <= 0 ? Step.HOLD : Step.of(-allowed, "cut:above-D");
    }

    private static int cutOf(ModelReading reading, double share) {
        return Math.max(1, (int) Math.round(reading.threadsNotRunning() + reading.cutBase() * share));
    }

    static double aboveDCutShare(ModelReading reading) {
        return between(SMALLEST_ABOVE_D_CUT_SHARE, LARGEST_ABOVE_D_CUT_SHARE, aboveDCurve(reading));
    }

    static double aboveDCutLimit(ModelReading reading) {
        return between(SMALLEST_ABOVE_D_CUT_LIMIT, LARGEST_ABOVE_D_CUT_LIMIT, aboveDCurve(reading));
    }

    static boolean stillDraining(ModelReading reading) {
        return reading.history().highestRunningOfNewestTwo() > reading.threads() + RUNNING_ABOVE_THREADS_WHILE_DRAINING;
    }

    int threadsTheSourceCarriesAtTarget(ModelReading reading) {
        double readingsPerSecond = reading.history().weightedReadingsPerSecond();
        if (Double.isNaN(readingsPerSecond) || readingsPerSecond <= 0) {
            return 0;
        }
        return (int) Math.round(threadRate.threadsFor(reading, readingsPerSecond));
    }

    private static double aboveDCurve(ModelReading reading) {
        double excessOverTarget = (reading.newest() - reading.target()) / reading.target();
        return ABOVE_D_CUT.applyAsDouble(excessOverTarget / EXCESS_OVER_TARGET_FOR_LARGEST_CUT);
    }

    private static double between(double smallest, double largest, double rise) {
        return smallest + (largest - smallest) * rise;
    }

    private static boolean latencyClearlyAboveNoise(ModelReading reading) {
        if (reading.settledBlocks() < 1) {
            return false;
        }
        double noise = reading.history().noise(LatencyHistory.BLOCKS_KEPT);
        return noise > 0 && reading.newest() > reading.holdHigh() + NOISE_MULTIPLE_FOR_ONE_BLOCK_CUT * noise;
    }

    private static Step fastCutForOneBlock(ModelReading reading) {
        return cutToTarget(reading, "cut:one-block", reading.newest());
    }

    private static Step cutToTarget(ModelReading reading, String rule, double latency) {
        int cut = cutOf(reading, 1 - reading.target() / latency);
        return Step.of(-cutThatStaysInHoldBand(cut, latency, reading), rule);
    }

    private static int cutThatStaysInHoldBand(int cut, double latency, ModelReading reading) {
        double runningThreadsThatCanGo = (latency - reading.holdLow())
                / ModelReading.latencyAddedPerThread(latency, reading.cutBase());
        return Math.min(cut, (int) Math.floor(reading.threadsNotRunning() + runningThreadsThatCanGo));
    }
}
