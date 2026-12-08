package com.palmyralabs.taskmesh.max.pressure;

import java.util.Map;
import java.util.TreeMap;

final class PressureCell {

    final int channel;
    final String key;
    final ChannelSettings.Scope scope;
    final ReadingTracker readings;
    final UsageModeDetector usage;
    private final Map<String, Integer> steps = new TreeMap<>();
    private CellState state = CellState.NEW;
    private long lastStepNanos;
    private int lastStep;
    private String lastReason = "-";
    private double lastTail = Double.NaN;
    private long lastHeldNanos;
    private boolean staleLowApplied;
    private boolean retired;
    private long silenceAlreadyCut;

    PressureCell(int channel, String key, ChannelSettings.Scope scope, ReadingHistorySettings history) {
        this.channel = channel;
        this.key = key;
        this.scope = scope;
        this.readings = new ReadingTracker(history.slowestReadingsKept(), history.blocksKept());
        this.usage = new CusSrDetector();
    }

    String modelKey() {
        return channel + "/" + key;
    }

    boolean isPartition() {
        return scope == ChannelSettings.Scope.PARTITION;
    }

    boolean isNode() {
        return scope == ChannelSettings.Scope.NODE;
    }

    void retire() {
        retired = true;
    }

    boolean isRetired() {
        return retired;
    }

    CellState state() {
        return state;
    }

    void enter(CellState next) {
        state = next;
    }

    void freshBlock(double tail) {
        state = CellState.FRESH;
        staleLowApplied = false;
        lastTail = tail;
    }

    void markHeld(long now) {
        lastHeldNanos = now;
        state = CellState.HELD;
    }

    long lastHeldNanos() {
        return lastHeldNanos;
    }

    boolean staleLowApplied() {
        return staleLowApplied;
    }

    void applyStaleLow() {
        staleLowApplied = true;
        state = CellState.STALE_LOW;
    }

    boolean claimSilentCut(long silenceStartedAt) {
        if (silenceAlreadyCut == silenceStartedAt) {
            return false;
        }
        silenceAlreadyCut = silenceStartedAt;
        return true;
    }

    void recordStep(int step, String reason, long now) {
        lastStep = step;
        lastReason = reason;
        lastStepNanos = now;
        countStep(reason);
    }

    void countStep(String reason) {
        steps.merge(reason, 1, Integer::sum);
    }

    int lastStep() {
        return lastStep;
    }

    String lastReason() {
        return lastReason;
    }

    long lastStepNanos() {
        return lastStepNanos;
    }

    double lastTail() {
        return lastTail;
    }

    Map<String, Integer> steps() {
        return Map.copyOf(steps);
    }
}
