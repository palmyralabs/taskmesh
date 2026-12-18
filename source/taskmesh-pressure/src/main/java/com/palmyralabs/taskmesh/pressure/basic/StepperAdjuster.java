/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.basic;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

public final class StepperAdjuster implements PressureAdjuster {

    static final double CUT_SHARE = 0.25;
    static final int SETTLE_BLOCKS = 2;
    static final double GROWTH_MARGIN = 0.10;
    static final double COURTESY_GROWTH_MARGIN = 0.20;
    static final int CALM_BLOCKS = 2;
    static final int COURTESY_CALM_BLOCKS = 4;

    private long lastBlock = -1;
    private int blocksSinceCut = SETTLE_BLOCKS;
    private int calmBlocks;
    private String lastRule;

    @Override
    public int step(PressureView view, int current) {
        if (view.failing()) {
            return cut(current, "failing");
        }
        if (alreadySeen(view)) {
            return 0;
        }
        blocksSinceCut++;
        double latency = view.newest();
        double limitD = view.band().high();
        if (Double.isNaN(latency)) {
            return 0;
        }
        if (latency > limitD) {
            calmBlocks = 0;
            return settled() ? cut(current, "cut:above-D") : 0;
        }
        if (latency > limitD * (1 - growthMargin(view.mode()))) {
            calmBlocks = 0;
            return 0;
        }
        calmBlocks++;
        boolean calmLongEnough = calmBlocks >= calmBlocksNeeded(view.mode());
        if (calmLongEnough && settled() && view.saturated()) {
            calmBlocks = 0;
            lastRule = "grow";
            return 1;
        }
        return 0;
    }

    private int cut(int current, String rule) {
        blocksSinceCut = 0;
        calmBlocks = 0;
        lastRule = rule;
        return -Math.max(1, (int) Math.round(current * CUT_SHARE));
    }

    private boolean settled() {
        return blocksSinceCut > SETTLE_BLOCKS;
    }

    private boolean alreadySeen(PressureView view) {
        if (view.block() <= 0) {
            return false;
        }
        if (view.block() == lastBlock) {
            return true;
        }
        lastBlock = view.block();
        return false;
    }

    private static double growthMargin(Mode mode) {
        return mode == Mode.COURTESY ? COURTESY_GROWTH_MARGIN : GROWTH_MARGIN;
    }

    private static int calmBlocksNeeded(Mode mode) {
        return mode == Mode.COURTESY ? COURTESY_CALM_BLOCKS : CALM_BLOCKS;
    }

    @Override
    public double target(PressureBand band, Mode mode) {
        return band.high();
    }

    @Override
    public String rule() {
        return lastRule;
    }
}
