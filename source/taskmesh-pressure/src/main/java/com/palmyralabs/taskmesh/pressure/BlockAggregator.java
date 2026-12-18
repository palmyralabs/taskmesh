/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.spi.pressure.BlockReadings;

final class BlockAggregator {

    private final int slowestReadingsKept;
    private Totals totals;

    private static final class Totals {
        long startedAtNanos;
        int readings;
        int timedReadings;
        long latencySum;
        int failures;
        int errors;
        final SlowestReadings slowest;

        Totals(int slowestReadingsKept) {
            this.slowest = new SlowestReadings(slowestReadingsKept);
        }
    }

    BlockAggregator(int slowestReadingsKept) {
        this.slowestReadingsKept = Math.max(1, slowestReadingsKept);
        this.totals = new Totals(this.slowestReadingsKept);
    }

    void record(ReadingType type, int value, int failureFloor, long now) {
        int latency = Math.max(0, value);
        if (type == ReadingType.FAILURE) {
            latency = Math.max(latency, failureFloor);
            totals.failures++;
        } else {
            if (type == ReadingType.ERROR) {
                totals.errors++;
            }
            totals.timedReadings++;
            totals.slowest.add(latency);
        }
        if (totals.readings == 0) {
            totals.startedAtNanos = now;
        }
        totals.readings++;
        totals.latencySum += latency;
    }

    int readings() {
        return totals.readings;
    }

    long startedAtNanos() {
        return totals.startedAtNanos;
    }

    BlockReadings close(long now, int number, double meanRunning, long countedFromNanos) {
        Totals closing = totals;
        startNextBlock();
        double seconds = (now - countedFromNanos) / 1e9;
        return new BlockReadings(now, number, closing.readings, closing.timedReadings, closing.latencySum,
                closing.failures, closing.errors, closing.slowest.sorted(), meanRunning,
                seconds > 0 ? closing.readings / seconds : Double.NaN);
    }

    private void startNextBlock() {
        totals = new Totals(slowestReadingsKept);
    }
}
