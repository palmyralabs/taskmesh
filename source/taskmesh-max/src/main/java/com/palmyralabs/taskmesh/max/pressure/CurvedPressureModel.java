package com.palmyralabs.taskmesh.max.pressure;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.palmyralabs.taskmesh.api.PressureBand;

public final class CurvedPressureModel implements PressureModel {

    static final double HOLD_BAND_SHARE_OF_TARGET = 0.05;
    static final int BLOCKS_TO_SETTLE_AFTER_CUT = 2;
    private static final int NOT_DRAINED_YET = -1;
    static final double OVERCLOCK_LIFT = 0.05;

    private final DropCurve dropCurve = new DropCurve();
    private final Map<String, State> states = new ConcurrentHashMap<>();

    private static final class State {
        final LatencyHistory history = new LatencyHistory();
        final TailGuard tail = new TailGuard();
        final GrowthCurve growth = new GrowthCurve();
        String lastRule;
        int blocksSinceStepBeforeLastStep = 1_000_000;
        int directionBeforeLastStep;
        int blocksSinceStep = 1_000_000;
        int blocksSinceDrained = 1_000_000;
        int lastStepDirection;
        long lastBlockNumber = -1;
    }

    @Override
    public double target(PressureBand band) {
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
    public int step(String key, PressureView view, int current) {
        State state = states.computeIfAbsent(key, k -> new State());
        synchronized (state) {
            double target = target(view.band(), view.mode());
            double newest = view.newest();
            if (view.failing()) {
                state.blocksSinceStep = 0;
                state.blocksSinceDrained = NOT_DRAINED_YET;
                state.lastStepDirection = -1;
                double cutBase = ModelReading.cutBase(current, state.history.weightedRunningWith(view.meanRunning()));
                return follow(state,
                        dropCurve.fastCutForFailing(current, cutBase, target, state.history.weightedWith(newest)));
            }
            if (alreadySeen(state, view)) {
                return 0;
            }
            remember(state, view, newest, current);
            double latest = state.blocksSinceStep < 2 ? state.history.newest() : state.history.weightedLatest();
            boolean belowR = Double.isNaN(latest) || latest < view.band().low();
            int step = decide(state, reading(state, view, current, target, latest, belowR));
            if (step != 0) {
                state.blocksSinceStepBeforeLastStep = state.blocksSinceStep;
                state.directionBeforeLastStep = state.lastStepDirection;
                state.blocksSinceStep = 0;
                state.lastStepDirection = Integer.signum(step);
                if (step < 0) {
                    state.blocksSinceDrained = NOT_DRAINED_YET;
                }
            }
            return step;
        }
    }

    private int decide(State state, ModelReading reading) {
        state.growth.noteWhereLatencyIs(reading);
        Step drop = dropCurve.decide(reading);
        if (drop.decided()) {
            return follow(state, drop);
        }
        Step tail = state.tail.decide(state.history, reading.settledBlocks(), reading.threads());
        if (tail.decided()) {
            return follow(state, tail);
        }
        return follow(state, state.growth.decide(reading, state.tail));
    }

    private static int follow(State state, Step step) {
        if (step.rule() != null) {
            state.lastRule = step.rule();
        }
        return step.threads();
    }

    private static boolean alreadySeen(State state, PressureView view) {
        if (view.block() <= 0) {
            return false;
        }
        if (view.block() == state.lastBlockNumber) {
            return true;
        }
        state.lastBlockNumber = view.block();
        return false;
    }

    private static void remember(State state, PressureView view, double newest, int current) {
        state.blocksSinceStep++;
        if (state.blocksSinceDrained != NOT_DRAINED_YET) {
            state.blocksSinceDrained++;
        } else if (drainedAfterCut(state, view, current)) {
            state.blocksSinceDrained = 1;
        }
        state.history.add(newest, TailGuard.pulledAway(view.tail(), newest), view.meanRunning(),
                view.readingsPerSecond());
    }

    private static ModelReading reading(State state, PressureView view, int threads, double target, double latest,
            boolean belowR) {
        return new ModelReading(state.history, latest, threads, target, view.band().high(),
                target * (1 - HOLD_BAND_SHARE_OF_TARGET),
                Math.min(target * (1 + HOLD_BAND_SHARE_OF_TARGET), view.band().high() - 1),
                blocksSinceThreadsSettled(state), belowR, view,
                ModelReading.cutBase(threads, state.history.weightedRunning()));
    }

    private static boolean drainedAfterCut(State state, PressureView view, int current) {
        if (Double.isNaN(view.meanRunning())) {
            return state.blocksSinceStep > BLOCKS_TO_SETTLE_AFTER_CUT;
        }
        return view.meanRunning() <= current + DropCurve.RUNNING_ABOVE_THREADS_WHILE_DRAINING;
    }

    private static int blocksSinceThreadsSettled(State state) {
        int sinceStep = state.lastStepDirection < 0 ? Math.max(0, state.blocksSinceDrained) : state.blocksSinceStep;
        return Math.min(state.history.size(), sinceStep);
    }

    @Override
    public void refused(String key) {
        State state = states.get(key);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.blocksSinceStep = state.blocksSinceStepBeforeLastStep;
            state.lastStepDirection = state.directionBeforeLastStep;
        }
    }

    @Override
    public String rule(String key) {
        State state = states.get(key);
        return state == null ? null : state.lastRule;
    }

    @Override
    public double lastShare(String key) {
        State state = states.get(key);
        return state == null ? 0 : state.growth.lastShare();
    }

    @Override
    public void forget(String key) {
        states.remove(key);
    }
}
