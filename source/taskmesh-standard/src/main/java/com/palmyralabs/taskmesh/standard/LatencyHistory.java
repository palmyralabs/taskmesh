/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import java.util.function.ToDoubleFunction;

final class LatencyHistory {

    static final int BLOCKS_KEPT = 32;
    static final double NEWEST_BLOCK_WEIGHT = 0.7;

    private record ModelBlock(double latency, boolean tailPulledAway, double meanRunning, double readingsPerSecond) {
    }

    private final RingBuffer<ModelBlock> blocks = new RingBuffer<>(BLOCKS_KEPT);

    void add(double latency, boolean tailPulledAway) {
        add(latency, tailPulledAway, Double.NaN, Double.NaN);
    }

    void add(double latency, boolean tailPulledAway, double meanRunning) {
        add(latency, tailPulledAway, meanRunning, Double.NaN);
    }

    void add(double latency, boolean tailPulledAway, double meanRunning, double readingsPerSecond) {
        blocks.add(new ModelBlock(latency, tailPulledAway, meanRunning, readingsPerSecond));
    }

    double weightedRunning() {
        return weightedOfNewestTwo(ModelBlock::meanRunning);
    }

    double highestRunningOfNewestTwo() {
        double highest = Double.NaN;
        for (int i = Math.max(0, blocks.size() - 2); i < blocks.size(); i++) {
            double running = blocks.get(i).meanRunning();
            if (!Double.isNaN(running) && (Double.isNaN(highest) || running > highest)) {
                highest = running;
            }
        }
        return highest;
    }

    double weightedReadingsPerSecond() {
        return weightedOfNewestTwo(ModelBlock::readingsPerSecond);
    }

    private double weightedOfNewestTwo(ToDoubleFunction<ModelBlock> value) {
        if (blocks.isEmpty()) {
            return Double.NaN;
        }
        double newestValue = value.applyAsDouble(blocks.newest());
        if (Double.isNaN(newestValue) || blocks.size() < 2) {
            return newestValue;
        }
        double valueBefore = value.applyAsDouble(blocks.get(blocks.size() - 2));
        return Double.isNaN(valueBefore) ? newestValue : weighted(newestValue, valueBefore);
    }

    double weightedRunningWith(double incoming) {
        if (Double.isNaN(incoming) || blocks.isEmpty() || Double.isNaN(blocks.newest().meanRunning())) {
            return incoming;
        }
        return weighted(incoming, blocks.newest().meanRunning());
    }

    int size() {
        return blocks.size();
    }

    double newest() {
        return blocks.newest().latency();
    }

    double weightedLatest() {
        if (blocks.size() < 2) {
            return newest();
        }
        return weighted(newest(), latency(blocks.size() - 2));
    }

    double weightedWith(double incoming) {
        return blocks.isEmpty() ? incoming : weighted(incoming, newest());
    }

    private static double weighted(double newestBlock, double blockBefore) {
        return NEWEST_BLOCK_WEIGHT * newestBlock + (1 - NEWEST_BLOCK_WEIGHT) * blockBefore;
    }

    boolean newestTailPulledAway() {
        return blocks.newest().tailPulledAway();
    }

    double mean(int newest) {
        int from = firstOfNewest(newest);
        double sum = 0;
        for (int i = from; i < blocks.size(); i++) {
            sum += latency(i);
        }
        return sum / (blocks.size() - from);
    }

    record Excursion(double sum, double mean) {
    }

    Excursion excursionAbove(double level, int newest) {
        double sum = 0;
        double latencies = 0;
        int counted = 0;
        for (int i = firstOfNewest(newest); i < blocks.size(); i++) {
            sum = Math.max(0, sum + latency(i) - level);
            if (sum == 0) {
                latencies = 0;
                counted = 0;
            } else {
                latencies += latency(i);
                counted++;
            }
        }
        return new Excursion(sum, counted == 0 ? Double.NaN : latencies / counted);
    }

    double max(int newest) {
        double max = 0;
        for (int i = firstOfNewest(newest); i < blocks.size(); i++) {
            max = Math.max(max, latency(i));
        }
        return max;
    }

    double noise(int newest) {
        return noiseBetween(firstOfNewest(newest), blocks.size());
    }

    double noiseBeforeNewest(int newest) {
        return noiseBetween(firstOfNewest(newest), blocks.size() - 1);
    }

    double blockBeforeNewest() {
        return blocks.size() < 2 ? Double.NaN : latency(blocks.size() - 2);
    }

    private double noiseBetween(int from, int end) {
        if (end - from < 3) {
            return 0;
        }
        double sumOfSquares = 0;
        for (int i = from + 1; i < end; i++) {
            double change = latency(i) - latency(i - 1);
            sumOfSquares += change * change;
        }
        return Math.sqrt(sumOfSquares / (end - from - 1) / 2);
    }

    double docsPerRunningThread(int newest, double low, double high, int fewestBlocks) {
        double docs = 0;
        double running = 0;
        int counted = 0;
        for (int i = firstOfNewest(newest); i < blocks.size(); i++) {
            ModelBlock block = blocks.get(i);
            boolean inBand = block.latency() >= low && block.latency() <= high;
            if (inBand && block.meanRunning() > 0 && block.readingsPerSecond() >= 0) {
                docs += block.readingsPerSecond();
                running += block.meanRunning();
                counted++;
            }
        }
        return counted < fewestBlocks ? Double.NaN : docs / running;
    }

    boolean lastAddedThreadsStoppedRaisingRate(int blocksSinceStep, double share) {
        int before = blocks.size() - 1 - blocksSinceStep;
        if (blocksSinceStep < 1 || before < 0) {
            return false;
        }
        ModelBlock older = blocks.get(before);
        ModelBlock newer = blocks.newest();
        double addedThreads = newer.meanRunning() - older.meanRunning();
        boolean measurable = addedThreads >= 0.5 && older.meanRunning() > 0 && older.readingsPerSecond() > 0
                && newer.readingsPerSecond() >= 0;
        if (!measurable) {
            return false;
        }
        double gainPerAddedThread = (newer.readingsPerSecond() - older.readingsPerSecond()) / addedThreads;
        return gainPerAddedThread < share * older.readingsPerSecond() / older.meanRunning();
    }

    double meanOfOlder(int skipNewest, int upToNewest) {
        double sum = 0;
        int counted = 0;
        for (int i = blocks.size() - 1 - skipNewest; i >= 0 && i >= blocks.size() - upToNewest; i--) {
            sum += latency(i);
            counted++;
        }
        return counted == 0 ? Double.NaN : sum / counted;
    }

    int tailBlocks(int newest) {
        int count = 0;
        for (int i = firstOfNewest(newest); i < blocks.size(); i++) {
            count += blocks.get(i).tailPulledAway() ? 1 : 0;
        }
        return count;
    }

    int tailBlocks() {
        return tailBlocks(blocks.size());
    }

    private double latency(int fromOldest) {
        return blocks.get(fromOldest).latency();
    }

    private int firstOfNewest(int newest) {
        return Math.max(0, blocks.size() - newest);
    }
}
