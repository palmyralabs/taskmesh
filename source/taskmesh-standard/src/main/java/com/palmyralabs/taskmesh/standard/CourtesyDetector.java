/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import java.util.Arrays;
import java.util.List;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

public final class CourtesyDetector implements UsageModeDetector {

    static final int COURTESY_BLOCKS = 3;
    static final int EXIT_BLOCKS = 3;

    private Mode mode = Mode.NORMAL;
    private int blocksAtOrBelowLine;

    public static double courtesyLine(PressureBand band) {
        return 2.0 * band.high() - band.low();
    }

    public static double medianBody(List<Block> recent) {
        if (recent.size() < COURTESY_BLOCKS) {
            return Double.NaN;
        }
        double[] bodies = new double[COURTESY_BLOCKS];
        for (int i = 0; i < COURTESY_BLOCKS; i++) {
            bodies[i] = recent.get(recent.size() - COURTESY_BLOCKS + i).body();
            if (Double.isNaN(bodies[i])) {
                return Double.NaN;
            }
        }
        Arrays.sort(bodies);
        return bodies[COURTESY_BLOCKS / 2];
    }

    @Override
    public Mode add(Block block, PressureBand band) {
        return add(List.of(block), band, 1);
    }

    @Override
    public Mode add(List<Block> recent, PressureBand band, int liveNodes) {
        Block newest = recent.get(recent.size() - 1);
        if (mode == Mode.COURTESY) {
            countBlockAtOrBelowLine(newest, band);
            if (blocksAtOrBelowLine >= EXIT_BLOCKS) {
                reset();
            }
            return mode;
        }
        if (otherUsersAreBusy(recent, band)) {
            mode = Mode.COURTESY;
            blocksAtOrBelowLine = 0;
        }
        return mode;
    }

    private static boolean otherUsersAreBusy(List<Block> recent, PressureBand band) {
        return medianBody(recent) > courtesyLine(band);
    }

    private void countBlockAtOrBelowLine(Block block, PressureBand band) {
        blocksAtOrBelowLine = block.body() <= courtesyLine(band) ? blocksAtOrBelowLine + 1 : 0;
    }

    @Override
    public void reset() {
        mode = Mode.NORMAL;
        blocksAtOrBelowLine = 0;
    }

    @Override
    public Mode mode() {
        return mode;
    }

    @Override
    public double score() {
        return Double.NaN;
    }
}
