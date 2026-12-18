/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Block;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

abstract class AbstractChangeDetector {

    static final double QUIET = -0.1;
    static final double NORMAL = 0.3;
    static final double SIGMA = 0.25;
    static final double UP = 5;
    static final double DOWN = 20;
    static final double FILL = 0.8;

    private final LoadShareScore share;
    private double toQuiet;
    private double fromQuiet;
    private double score = Double.NaN;
    private Mode mode = Mode.NORMAL;

    AbstractChangeDetector(LoadShareScore share) {
        this.share = share;
    }

    abstract double step(double statistic, double llr);

    abstract double threshold(double a);

    Mode add(Block block, PressureBand band) {
        double u = share.of(block.body(), block.docsPerSecond(), band);
        if (Double.isNaN(u)) {
            score = Double.NaN;
            return mode;
        }
        score = u;
        Mode next = mode;
        switch (mode) {
        case OVERCLOCK -> {
            fromQuiet = step(fromQuiet, llr(u, QUIET, NORMAL));
            if (passed(fromQuiet, UP)) {
                next = Mode.NORMAL;
            }
        }
        case NORMAL -> {
            toQuiet = weFilledTheRoom(block) ? step(toQuiet, llr(u, NORMAL, QUIET)) : 0;
            if (passed(toQuiet, DOWN)) {
                next = Mode.OVERCLOCK;
            }
        }
        }
        if (next != mode) {
            toQuiet = fromQuiet = 0;
            mode = next;
        }
        return mode;
    }

    private boolean weFilledTheRoom(Block block) {
        return block.docsPerSecond() >= FILL * share.l0();
    }

    private static double llr(double u, double from, double to) {
        return (to - from) * (u - (from + to) / 2) / (SIGMA * SIGMA);
    }

    private boolean passed(double statistic, double a) {
        return statistic > threshold(a);
    }

    Mode mode() {
        return mode;
    }

    void reset() {
        toQuiet = fromQuiet = 0;
        score = Double.NaN;
        mode = Mode.NORMAL;
    }

    double score() {
        return score;
    }
}
