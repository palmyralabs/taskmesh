/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

final class PartitionRates {

    static final long EXHAUSTED_SECONDS = 5;
    static final double MIN_SAMPLE_SECONDS = 0.2;
    static final double RATE_SMOOTHING = 0.3;
    static final double MIN_RATE_PER_THREAD = 0.01;

    private static final class Rate {
        double perThread = -1;
        long lastTaken;
        int lastActive;
        long exhaustedUntilNanos;
        boolean seen;
    }

    private final double coldTaskSeconds;
    private final Map<String, Rate> rates = new HashMap<>();
    private long lastSampleNanos = -1;

    PartitionRates(double coldTaskSeconds) {
        this.coldTaskSeconds = coldTaskSeconds;
    }

    void sample(List<PartitionSnapshot> partitions, long nanoTime) {
        double elapsed = lastSampleNanos < 0 ? 0 : (nanoTime - lastSampleNanos) / 1_000_000_000.0;
        boolean longEnough = elapsed >= MIN_SAMPLE_SECONDS;
        for (PartitionSnapshot partition : partitions) {
            Rate rate = rate(partition.partitionKey());
            if (!rate.seen) {
                rate.seen = true;
                rate.lastTaken = partition.taken();
                rate.lastActive = partition.active();
                continue;
            }
            if (!longEnough) {
                continue;
            }
            double threads = (rate.lastActive + partition.active()) / 2.0;
            if (threads > 0) {
                double observed = (partition.taken() - rate.lastTaken) / elapsed / Math.max(1.0, threads);
                rate.perThread = rate.perThread < 0 ? observed
                        : (1 - RATE_SMOOTHING) * rate.perThread + RATE_SMOOTHING * observed;
            }
            rate.lastTaken = partition.taken();
            rate.lastActive = partition.active();
        }
        if (lastSampleNanos < 0 || longEnough) {
            lastSampleNanos = nanoTime;
        }
    }

    double perThread(String key) {
        Rate rate = rates.get(key);
        double measured = rate == null ? -1 : rate.perThread;
        return measured < 0 ? 1.0 / coldTaskSeconds : Math.max(MIN_RATE_PER_THREAD, measured);
    }

    boolean isExhausted(String key, long nanoTime) {
        return rate(key).exhaustedUntilNanos - nanoTime > 0;
    }

    void markExhausted(String key, long nanoTime) {
        rate(key).exhaustedUntilNanos = nanoTime + TimeUnit.SECONDS.toNanos(EXHAUSTED_SECONDS);
    }

    void clearExhaustedIfKnown(String key, long nanoTime) {
        Rate rate = rates.get(key);
        if (rate != null) {
            rate.exhaustedUntilNanos = nanoTime;
        }
    }

    void forget(String key) {
        rates.remove(key);
    }

    private Rate rate(String key) {
        return rates.computeIfAbsent(key, k -> new Rate());
    }
}
