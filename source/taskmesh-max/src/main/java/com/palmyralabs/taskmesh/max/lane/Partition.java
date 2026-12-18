/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.util.ArrayDeque;

import com.palmyralabs.taskmesh.pressure.CountListener;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

final class Partition {

    final String key;
    final ArrayDeque<PartitionedTask> queue = new ArrayDeque<>();
    final CountListener running;
    int allotment;
    int active;
    long taken;
    long takenAtLastCycle;
    boolean saturated;
    int idleCycles;

    Partition(String key, int allotment) {
        this(key, allotment, CountListener.NONE);
    }

    Partition(String key, int allotment, CountListener running) {
        this.key = key;
        this.allotment = allotment;
        this.running = running;
    }

    void started() {
        active++;
        running.onChanged(active);
    }

    void finished() {
        active--;
        running.onChanged(active);
    }

    boolean hasWork() {
        return !queue.isEmpty();
    }

    boolean hasRoom() {
        return active < allotment;
    }

    int queued() {
        return queue.size();
    }

    boolean live(int liveCycles) {
        return active > 0 || !queue.isEmpty() || (taken > 0 && idleCycles < liveCycles);
    }

    PartitionSnapshot snapshot(int liveCycles) {
        return new PartitionSnapshot(key, allotment, active, queue.size(), taken, saturated, live(liveCycles));
    }
}
