/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

final class CurveGrowth implements GrowthPolicy {

    private final GrowthSteps steps = new GrowthSteps();

    @Override
    public void noteWhereLatencyIs(ModelReading reading) {
        steps.noteWhereLatencyIs(reading);
    }

    @Override
    public double lastShare() {
        return steps.lastShare();
    }

    @Override
    public Step decide(ModelReading reading, TailGuard tail) {
        if (!GrowthSteps.everyAllottedThreadRan(reading) || !calmEnoughToGrow(reading)) {
            return Step.HOLD;
        }
        return reading.belowR() ? fastGrowth(reading, tail) : steadyGrowth(reading, tail);
    }

    private static boolean calmEnoughToGrow(ModelReading reading) {
        int growthBlocks = GrowthSteps.growthBlocks(reading);
        LatencyHistory history = reading.history();
        if (history.size() < growthBlocks || reading.settledBlocks() < GrowthSteps.FRESH_BLOCKS_BEFORE_GROWTH) {
            return false;
        }
        if (history.max(Math.min(reading.settledBlocks(), growthBlocks)) >= reading.target()) {
            return false;
        }
        return history.mean(growthBlocks) < reading.target() * (1 - GrowthSteps.GROWTH_STOPS_BELOW_TARGET_SHARE);
    }

    private Step fastGrowth(ModelReading reading, TailGuard tail) {
        double share = steps.share(reading, GrowthSteps.GROWTH_BLOCKS_BELOW_R);
        double older = GrowthSteps.olderBlocksFactor(reading);
        steps.lastShare(share);
        return GrowthSteps.limited(reading, tail, GrowthSteps.alongCurve(reading.threads(), share, older), "grow");
    }

    private Step steadyGrowth(ModelReading reading, TailGuard tail) {
        double share = steps.share(reading, GrowthSteps.GROWTH_BLOCKS_FROM_R);
        steps.lastShare(share);
        if (GrowthSteps.inCourtesy(reading)) {
            share *= GrowthSteps.COURTESY_GROWTH_FACTOR;
        }
        return GrowthSteps.limited(reading, tail, GrowthSteps.alongCurve(reading.threads(), share, 1), "grow");
    }
}
