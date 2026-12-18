/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

final class PressureCell {

    final int channel;
    final String key;
    final ChannelSettings.Scope scope;
    final ReadingTracker readings;
    final PressureDetector detector;
    final UsageModeDetector usage;
    final PressureAdjuster adjuster;
    private final RingBuffer<PressureBlock> blocks;
    private final Map<String, Integer> steps = new TreeMap<>();
    private CellState state = CellState.NEW;
    private long lastStepNanos;
    private int lastStep;
    private String lastReason = "-";
    private double lastTail = Double.NaN;
    private long lastHeldNanos;
    private boolean staleLowApplied;
    private long silenceAlreadyCut;

    PressureCell(int channel, String key, ChannelSettings.Scope scope, ReadingHistorySettings history,
            PressureRoles roles) {
        this.channel = channel;
        this.key = key;
        this.scope = scope;
        this.readings = roles.readingTracker();
        this.detector = roles.detector();
        this.usage = roles.usageMode();
        this.adjuster = roles.adjuster();
        this.blocks = new RingBuffer<>(history.blocksKept());
    }

    synchronized void addBlock(PressureBlock block) {
        blocks.add(block);
    }

    synchronized PressureBlock latestBlock() {
        return blocks.newest();
    }

    synchronized List<PressureBlock> newestBlocks(int count) {
        return blocks.newest(count);
    }

    synchronized long closedCount() {
        return blocks.added();
    }

    boolean isPartition() {
        return scope == ChannelSettings.Scope.PARTITION;
    }

    boolean isNode() {
        return scope == ChannelSettings.Scope.NODE;
    }

    void retire() {
        readings.retire();
    }

    boolean isRetired() {
        return readings.isRetired();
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
