/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

public final class CurvedPressureAdjuster implements PressureAdjuster {

    static final double HOLD_BAND_SHARE_OF_TARGET = 0.05;
    static final int BLOCKS_TO_SETTLE_AFTER_CUT = 2;
    private static final int NOT_DRAINED_YET = -1;
    static final double OVERCLOCK_LIFT = 0.05;

    private final DropCurve dropCurve;
    private final GrowthPolicy growth;
    private final LatencyHistory history = new LatencyHistory();
    private final TailGuard tail = new TailGuard();
    private String lastRule;
    private int blocksSinceStepBeforeLastStep = 1_000_000;
    private int directionBeforeLastStep;
    private int blocksSinceStep = 1_000_000;
    private int blocksSinceDrained = 1_000_000;
    private int lastStepDirection;
    private long lastBlockNumber = -1;

    CurvedPressureAdjuster(GrowthPolicy growth, ThreadRate threadRate, boolean confirmAboveD) {
        this.growth = growth;
        this.dropCurve = new DropCurve(threadRate, confirmAboveD);
    }

    public static CurvedPressureAdjuster hover() {
        return confirmedAboveD();
    }

    public static CurvedPressureAdjuster everyBlockAboveD() {
        return new CurvedPressureAdjuster(new CurveGrowth(), new FormulaThreadRate(), DropCurve.EVERY_BLOCK_ABOVE_D);
    }

    public static CurvedPressureAdjuster confirmedAboveD() {
        return new CurvedPressureAdjuster(new CurveGrowth(), new FormulaThreadRate(), DropCurve.CONFIRMED_ABOVE_D);
    }

    static double target(PressureBand band) {
        return band.midpoint();
    }

    @Override
    public double target(PressureBand band, UsageModeDetector.Mode mode) {
        double target = target(band);
        if (mode != UsageModeDetector.Mode.OVERCLOCK) {
            return target;
        }
        double lifted = Math.max(target * (1 + OVERCLOCK_LIFT), target + (band.high() - target) / 2.0);
        return Math.max(target, Math.min(lifted, band.high() - 1));
    }

    @Override
    public int step(PressureView view, int current) {
        double target = target(view.band(), view.mode());
        double newest = view.newest();
        if (view.failing()) {
            blocksSinceStep = 0;
            blocksSinceDrained = NOT_DRAINED_YET;
            lastStepDirection = -1;
            double cutBase = ModelReading.cutBase(current, history.weightedRunningWith(view.meanRunning()));
            return follow(dropCurve.fastCutForFailing(current, cutBase, target, history.weightedWith(newest)));
        }
        if (alreadySeen(view)) {
            return 0;
        }
        remember(view, newest, current);
        double latest = blocksSinceStep < 2 ? history.newest() : history.weightedLatest();
        boolean belowR = Double.isNaN(latest) || latest < view.band().low();
        int step = decide(reading(view, current, target, latest, belowR));
        if (step != 0) {
            blocksSinceStepBeforeLastStep = blocksSinceStep;
            directionBeforeLastStep = lastStepDirection;
            blocksSinceStep = 0;
            lastStepDirection = Integer.signum(step);
            if (step < 0) {
                blocksSinceDrained = NOT_DRAINED_YET;
            }
        }
        return step;
    }

    private int decide(ModelReading reading) {
        growth.noteWhereLatencyIs(reading);
        Step drop = dropCurve.decide(reading);
        if (drop.decided()) {
            return follow(drop);
        }
        Step tailStep = tail.decide(history, reading.settledBlocks(), reading.threads());
        if (tailStep.decided()) {
            return follow(tailStep);
        }
        return follow(growth.decide(reading, tail));
    }

    private int follow(Step step) {
        if (step.rule() != null) {
            lastRule = step.rule();
        }
        return step.threads();
    }

    private boolean alreadySeen(PressureView view) {
        if (view.block() <= 0) {
            return false;
        }
        if (view.block() == lastBlockNumber) {
            return true;
        }
        lastBlockNumber = view.block();
        return false;
    }

    private void remember(PressureView view, double newest, int current) {
        blocksSinceStep++;
        if (blocksSinceDrained != NOT_DRAINED_YET) {
            blocksSinceDrained++;
        } else if (drainedAfterCut(view, current)) {
            blocksSinceDrained = 1;
        }
        history.add(newest, TailGuard.pulledAway(view.tail(), newest), view.meanRunning(), view.readingsPerSecond());
    }

    private ModelReading reading(PressureView view, int threads, double target, double latest, boolean belowR) {
        return new ModelReading(history, latest, threads, target, view.band().high(),
                target * (1 - HOLD_BAND_SHARE_OF_TARGET),
                Math.min(target * (1 + HOLD_BAND_SHARE_OF_TARGET), view.band().high() - 1), blocksSinceThreadsSettled(),
                belowR, view, ModelReading.cutBase(threads, history.weightedRunning()));
    }

    private boolean drainedAfterCut(PressureView view, int current) {
        if (Double.isNaN(view.meanRunning())) {
            return blocksSinceStep > BLOCKS_TO_SETTLE_AFTER_CUT;
        }
        return view.meanRunning() <= current + DropCurve.RUNNING_ABOVE_THREADS_WHILE_DRAINING;
    }

    private int blocksSinceThreadsSettled() {
        int sinceStep = lastStepDirection < 0 ? Math.max(0, blocksSinceDrained) : blocksSinceStep;
        return Math.min(history.size(), sinceStep);
    }

    @Override
    public void refused() {
        blocksSinceStep = blocksSinceStepBeforeLastStep;
        lastStepDirection = directionBeforeLastStep;
    }

    @Override
    public String rule() {
        return lastRule;
    }

    @Override
    public double lastShare() {
        return growth.lastShare();
    }
}
