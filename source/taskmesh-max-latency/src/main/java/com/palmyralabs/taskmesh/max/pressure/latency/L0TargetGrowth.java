package com.palmyralabs.taskmesh.max.pressure.latency;

final class L0TargetGrowth implements GrowthPolicy {

    static final double GAP_TO_L0_CLOSED = 0.5;
    static final double ADDED_THREAD_GAIN_SHARE = 0.5;

    private static final ThreadRate MEASURED = new MeasuredThreadRate();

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

    static int threadsThatGiveL0(ModelReading reading) {
        double l0 = reading.view().l0PerNode();
        return l0 > 0 ? (int) Math.floor(MEASURED.threadsFor(reading, l0)) : 0;
    }

    private static boolean belowL0Level(ModelReading reading) {
        return reading.threads() < threadsToPushTo(reading);
    }

    private static int threadsToPushTo(ModelReading reading) {
        boolean addedThreadsStoppedPaying = reading.history()
                .lastAddedThreadsStoppedRaisingRate(reading.settledBlocks(), ADDED_THREAD_GAIN_SHARE);
        return addedThreadsStoppedPaying ? 0 : threadsThatGiveL0(reading);
    }

    private static boolean calmEnoughToGrow(ModelReading reading) {
        int growthBlocks = GrowthSteps.growthBlocks(reading);
        boolean calm = latencyStayedBelow(reading, growthBlocks, reading.target()) && reading.history()
                .mean(growthBlocks) < reading.target() * (1 - GrowthSteps.GROWTH_STOPS_BELOW_TARGET_SHARE);
        return calm || clearlyBelowBandWithRoomToL0(reading);
    }

    private static boolean clearlyBelowBandWithRoomToL0(ModelReading reading) {
        return belowL0Level(reading)
                && latencyStayedBelow(reading, GrowthSteps.GROWTH_BLOCKS_BELOW_R, reading.holdLow());
    }

    private static boolean latencyStayedBelow(ModelReading reading, int blocks, double level) {
        LatencyHistory history = reading.history();
        if (history.size() < blocks || reading.settledBlocks() < GrowthSteps.FRESH_BLOCKS_BEFORE_GROWTH) {
            return false;
        }
        return history.max(Math.min(reading.settledBlocks(), blocks)) < level;
    }

    private Step fastGrowth(ModelReading reading, TailGuard tail) {
        double share = steps.share(reading, GrowthSteps.GROWTH_BLOCKS_BELOW_R);
        double older = GrowthSteps.olderBlocksFactor(reading);
        steps.lastShare(share);
        return towardL0OrAlongCurve(reading, tail, GrowthSteps.alongCurve(reading.threads(), share, older));
    }

    private Step steadyGrowth(ModelReading reading, TailGuard tail) {
        double share = steps.share(reading, GrowthSteps.GROWTH_BLOCKS_FROM_R);
        steps.lastShare(share);
        if (GrowthSteps.inCourtesy(reading)) {
            return GrowthSteps.limited(reading, tail,
                    GrowthSteps.alongCurve(reading.threads(), share * GrowthSteps.COURTESY_GROWTH_FACTOR, 1), "grow");
        }
        return towardL0OrAlongCurve(reading, tail, GrowthSteps.alongCurve(reading.threads(), share, 1));
    }

    private Step towardL0OrAlongCurve(ModelReading reading, TailGuard tail, int alongCurve) {
        int threads = reading.threads();
        int towardL0 = (int) Math.ceil(Math.max(0, threadsToPushTo(reading) - threads) * GAP_TO_L0_CLOSED);
        if (towardL0 > alongCurve) {
            steps.lastShare((double) towardL0 / threads);
            return GrowthSteps.limited(reading, tail, towardL0, "grow:toward-l0");
        }
        return GrowthSteps.limited(reading, tail, alongCurve, "grow");
    }
}
