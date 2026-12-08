package com.palmyralabs.taskmesh.max.pressure;

import java.util.List;
import java.util.function.LongToDoubleFunction;

import com.palmyralabs.taskmesh.api.ReadingType;

final class ReadingTracker {

    private final RingBuffer<BlockSummary> blocks;
    private final BlockAggregator openBlock;
    private long lastReadingNanos;
    private long totalReadings;

    ReadingTracker(int slowestReadingsKept, int blocksKept) {
        this.blocks = new RingBuffer<>(blocksKept);
        this.openBlock = new BlockAggregator(slowestReadingsKept);
    }

    void record(ReadingType type, int value, int failureFloor, long now) {
        openBlock.record(type, value, failureFloor, now);
        totalReadings++;
        lastReadingNanos = now;
    }

    BlockSummary closeIfAged(long now, long maxAgeNanos, int minReadings) {
        return closeIfAged(now, maxAgeNanos, minReadings, nanos -> Double.NaN);
    }

    BlockSummary closeIfAged(long now, long maxAgeNanos, int minReadings, LongToDoubleFunction meanRunningUntil) {
        if (!openBlockIsReadyToClose(now, maxAgeNanos, minReadings)) {
            return null;
        }
        BlockSummary previous = blocks.newest();
        long countedFrom = previous == null ? openBlock.startedAtNanos() : previous.closedAtNanos();
        BlockSummary summary = openBlock.close(now, blocks.nextNumber(), meanRunningUntil.applyAsDouble(now),
                countedFrom);
        blocks.add(summary);
        return summary;
    }

    private boolean openBlockIsReadyToClose(long now, long maxAgeNanos, int minReadings) {
        return openBlock.readings() >= Math.max(1, minReadings) && now - openBlock.startedAtNanos() >= maxAgeNanos;
    }

    static boolean isValid(BlockSummary block, long now, long validNanos) {
        return validNanos <= 0 || now - block.closedAtNanos() <= validNanos;
    }

    BlockSummary latestBlock() {
        return blocks.newest();
    }

    List<BlockSummary> newest(int count) {
        return blocks.newest(count);
    }

    long lastReadingNanos() {
        return lastReadingNanos;
    }

    long closedCount() {
        return blocks.added();
    }

    long totalReadings() {
        return totalReadings;
    }

    int openReadings() {
        return openBlock.readings();
    }
}
