/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.TimeUnit;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
final class PollCadence {

    static final long MIN_POLL_MILLIS = 1_000;
    static final long MAX_POLL_MILLIS = 600_000;
    static final int MIN_PAGE_SIZE = 16;
    static final int MAX_PAGE_SIZE = 512;

    private static final long BACKOFF_GROWTH = 2;

    private final long minDelayMillis;
    private final long maxDelayMillis;
    private final double targetDrainFraction;
    private final int regularCapacity;
    private final String nodeId;

    private double drainRatePerSecond;
    private long lastSampleNanos;
    private long lastSampleCount;
    private long currentDelayMillis;
    private long lastLoggedDelayMillis;

    PollCadence(SchedulingConfig config, int regularCapacity, String nodeId) {
        long max = config.getPollMaxMillis() > 0 ? config.getPollMaxMillis()
                : TimeUnit.SECONDS.toMillis(config.getQueryIntervalSeconds());
        this.minDelayMillis = clampMillis(config.getPollMinMillis());
        this.maxDelayMillis = Math.max(this.minDelayMillis, clampMillis(max));
        double fraction = config.getPollTargetDrainFraction();
        this.targetDrainFraction = fraction > 0 && fraction <= 1 ? fraction : 0.5;
        this.regularCapacity = Math.max(1, regularCapacity);
        this.nodeId = nodeId;
        this.currentDelayMillis = this.minDelayMillis;
        this.lastLoggedDelayMillis = this.minDelayMillis;
    }

    void reset(long consumed, long nanoTime) {
        this.lastSampleCount = consumed;
        this.lastSampleNanos = nanoTime;
    }

    long nextDelayMillis(long consumed, long nanoTime) {
        double elapsedSeconds = (nanoTime - lastSampleNanos) / 1_000_000_000.0;
        if (elapsedSeconds >= 0.001) {
            double observed = Math.max(0, consumed - lastSampleCount) / elapsedSeconds;
            drainRatePerSecond = drainRatePerSecond <= 0 ? observed : 0.7 * drainRatePerSecond + 0.3 * observed;
            lastSampleCount = consumed;
            lastSampleNanos = nanoTime;
        }

        long delay;
        if (drainRatePerSecond <= 0.5) {
            delay = Math.min(maxDelayMillis, currentDelayMillis * BACKOFF_GROWTH);
        } else {
            delay = (long) (1_000.0 * targetDrainFraction * regularCapacity / drainRatePerSecond);
        }
        delay = Math.max(minDelayMillis, Math.min(maxDelayMillis, delay));

        if (delay >= lastLoggedDelayMillis * 2 || delay * 2 <= lastLoggedDelayMillis) {
            log.debug("poll cadence {}ms -> {}ms on node {} (drain {} tasks/s, regular queue {})",
                    lastLoggedDelayMillis, delay, nodeId, Math.round(drainRatePerSecond), regularCapacity);
            lastLoggedDelayMillis = delay;
        }
        currentDelayMillis = delay;
        return delay;
    }

    int pageSize(int remainingCapacity, int configuredBatchSize) {
        if (remainingCapacity <= 0) {
            return 0;
        }
        int wanted = Math.min(remainingCapacity, Math.max(1, configuredBatchSize));
        return Math.max(MIN_PAGE_SIZE, Math.min(MAX_PAGE_SIZE, wanted));
    }

    private static long clampMillis(long millis) {
        return Math.max(MIN_POLL_MILLIS, Math.min(MAX_POLL_MILLIS, millis));
    }

    double drainRatePerSecond() {
        return drainRatePerSecond;
    }

    long currentDelayMillis() {
        return currentDelayMillis;
    }
}
