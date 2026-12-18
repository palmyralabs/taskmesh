/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.function.LongToDoubleFunction;

import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.spi.pressure.BlockReadings;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;

public final class BoundedReadingTracker implements ReadingTracker {

    private final BlockAggregator openBlock;
    private final int blocksKept;
    private long closedBlocks;
    private long lastClosedAtNanos;
    private long lastReadingNanos;
    private long totalReadings;
    private boolean retired;

    public BoundedReadingTracker(int slowestReadingsKept, int blocksKept) {
        this.openBlock = new BlockAggregator(slowestReadingsKept);
        this.blocksKept = Math.max(1, blocksKept);
    }

    public BoundedReadingTracker(ReadingHistorySettings history) {
        this(history.slowestReadingsKept(), history.blocksKept());
    }

    synchronized void record(ReadingType type, int value, int failureFloor, long now) {
        openBlock.record(type, value, failureFloor, now);
        totalReadings++;
        lastReadingNanos = now;
    }

    @Override
    public synchronized boolean recordUnlessRetired(ReadingType type, int value, int failureFloor, long now) {
        if (retired) {
            return false;
        }
        record(type, value, failureFloor, now);
        return true;
    }

    @Override
    public synchronized void retire() {
        retired = true;
    }

    @Override
    public synchronized boolean isRetired() {
        return retired;
    }

    BlockReadings closeIfAged(long now, long maxAgeNanos, int minReadings) {
        return closeIfAged(now, maxAgeNanos, minReadings, nanos -> Double.NaN);
    }

    @Override
    public synchronized BlockReadings closeIfAged(long now, long maxAgeNanos, int minReadings,
            LongToDoubleFunction meanRunningUntil) {
        if (!openBlockIsReadyToClose(now, maxAgeNanos, minReadings)) {
            return null;
        }
        long countedFrom = closedBlocks == 0 ? openBlock.startedAtNanos() : lastClosedAtNanos;
        int number = (int) (closedBlocks % blocksKept) + 1;
        BlockReadings closed = openBlock.close(now, number, meanRunningUntil.applyAsDouble(now), countedFrom);
        closedBlocks++;
        lastClosedAtNanos = now;
        return closed;
    }

    private boolean openBlockIsReadyToClose(long now, long maxAgeNanos, int minReadings) {
        return openBlock.readings() >= Math.max(1, minReadings) && now - openBlock.startedAtNanos() >= maxAgeNanos;
    }

    @Override
    public synchronized long lastReadingNanos() {
        return lastReadingNanos;
    }

    @Override
    public synchronized long totalReadings() {
        return totalReadings;
    }

    @Override
    public synchronized int openReadings() {
        return openBlock.readings();
    }
}
