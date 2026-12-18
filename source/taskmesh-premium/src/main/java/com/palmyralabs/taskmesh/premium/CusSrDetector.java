/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.standard.CourtesyDetector;

public final class CusSrDetector implements UsageModeDetector {

    private final LoadShareScore share;
    private final AbstractChangeDetector cusum;
    private final AbstractChangeDetector sr;
    static final int EXIT_BLOCKS = 3;

    private Mode mode = Mode.NORMAL;
    private final OverclockThroughput overclockThroughput = new OverclockThroughput();
    private final BlocksInARow aboveD = new BlocksInARow(EXIT_BLOCKS);
    private final BlocksInARow atOrBelowLine = new BlocksInARow(EXIT_BLOCKS);

    public CusSrDetector() {
        this.share = new LoadShareScore();
        this.cusum = new CUSUMChangeDetector(share);
        this.sr = new SRChangeDetector(share);
    }

    static Mode combine(Mode a, Mode b) {
        return a == Mode.OVERCLOCK && b == Mode.OVERCLOCK ? Mode.OVERCLOCK : Mode.NORMAL;
    }

    @Override
    public Mode add(Block block, PressureBand band) {
        return add(List.of(block), band, 1);
    }

    @Override
    public Mode add(List<Block> recent, PressureBand band, int liveNodes) {
        share.update(recent, band, liveNodes, mode == Mode.OVERCLOCK);
        Block block = recent.get(recent.size() - 1);
        boolean testsReadNoUsers = feedTests(block, band);
        if (mode == Mode.COURTESY) {
            countCourtesyBlock(block, band);
            if (courtesyHasEnded()) {
                reset();
            }
            return mode();
        }
        if (otherUsersAreBusy(recent, band)) {
            enterCourtesy();
            return mode();
        }
        if (!hasL0()) {
            reset();
            return mode();
        }
        if (mode == Mode.OVERCLOCK) {
            countOverclockBlock(block, band);
            if (overclockHasEnded()) {
                reset();
            }
            return mode();
        }
        mode = testsReadNoUsers ? Mode.OVERCLOCK : Mode.NORMAL;
        clearOverclockCounts();
        return mode();
    }

    private boolean feedTests(Block block, PressureBand band) {
        if (!hasL0()) {
            return false;
        }
        return combine(cusum.add(block, band), sr.add(block, band)) == Mode.OVERCLOCK;
    }

    private boolean hasL0() {
        return !Double.isNaN(share.l0());
    }

    private boolean otherUsersAreBusy(List<Block> recent, PressureBand band) {
        return CourtesyDetector.medianBody(recent) > CourtesyDetector.courtesyLine(band);
    }

    private void enterCourtesy() {
        reset();
        mode = Mode.COURTESY;
    }

    private void countCourtesyBlock(Block block, PressureBand band) {
        atOrBelowLine.count(block.body() <= CourtesyDetector.courtesyLine(band));
    }

    private boolean courtesyHasEnded() {
        return atOrBelowLine.reached();
    }

    private void countOverclockBlock(Block block, PressureBand band) {
        overclockThroughput.add(block.docsPerSecond());
        aboveD.count(block.body() > band.high());
    }

    private boolean overclockHasEnded() {
        return overclockThroughput.paysNoMoreThan(share.l0()) || aboveD.reached();
    }

    private void clearOverclockCounts() {
        overclockThroughput.reset();
        aboveD.reset();
    }

    @Override
    public void reset() {
        cusum.reset();
        sr.reset();
        mode = Mode.NORMAL;
        clearOverclockCounts();
        atOrBelowLine.reset();
    }

    @Override
    public double l0() {
        return share.l0();
    }

    @Override
    public String l0Source() {
        return share.source().name();
    }

    @Override
    public Mode mode() {
        return mode;
    }

    @Override
    public double score() {
        return cusum.score();
    }

    @Override
    public Map<String, Mode> members() {
        Map<String, Mode> out = new LinkedHashMap<>();
        out.put("cusum", cusum.mode());
        out.put("sr", sr.mode());
        return out;
    }
}
