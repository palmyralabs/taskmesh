/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.max.pressure.PressureSnapshot;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

final class SnapshotBuilder {

    private final SteeredLane lane;

    SnapshotBuilder(SteeredLane lane) {
        this.lane = lane;
    }

    PressureSnapshot of(PressureCell cell, PressureBand band, boolean held, int ceiling, int liveNodes, long now) {
        PressureBlock latest = cell.latestBlock();
        boolean node = cell.isNode();
        CellState state = !node && held ? CellState.HELD : cell.state();
        return new PressureSnapshot(cell.channel, cell.key, cell.scope.name(), state.name(), band.low(), band.high(),
                cell.adjuster.target(band, cell.usage.mode()), latest == null ? Double.NaN : latest.body(),
                latest == null ? 0 : latest.failureShare(), latest == null ? 0 : latest.errors(),
                cell.readings.totalReadings(), cell.closedCount(), cell.readings.openReadings(),
                millisSince(cell.readings.lastReadingNanos(), now),
                node ? ceilingShown(ceiling) : lane.allotment(cell.key),
                node ? lane.activeTotal() : lane.active(cell.key), latest == null ? Double.NaN : latest.meanRunning(),
                lane.currentPool(), cell.lastStep(), cell.lastReason(), millisSince(cell.lastStepNanos(), now),
                cell.adjuster.lastShare(), latest == null ? Double.NaN : latest.tail(),
                latest == null ? Double.NaN : latest.p95(), latest == null ? Double.NaN : latest.averageOfAll(),
                cell.steps(), cell.usage.mode().name(), cell.usage.score(), members(cell.usage), cell.usage.l0(),
                cell.usage.l0Source(), liveNodes);
    }

    private static long millisSince(long nanos, long now) {
        return nanos == 0 ? -1 : (now - nanos) / 1_000_000;
    }

    private static int ceilingShown(int ceiling) {
        return ceiling == Integer.MAX_VALUE ? -1 : ceiling;
    }

    private static String members(UsageModeDetector detector) {
        StringBuilder out = new StringBuilder();
        detector.members().forEach(
                (name, mode) -> out.append(out.isEmpty() ? "" : " ").append(name).append(':').append(mode.name()));
        return out.toString();
    }
}
