/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.util.Collection;
import java.util.Comparator;

final class NextPartitionChooser {

    private static final Comparator<Partition> MOST_NEEDED = (a, b) -> {
        int byRatio = Long.compare((long) a.active * b.allotment, (long) b.active * a.allotment);
        if (byRatio != 0) {
            return byRatio;
        }
        int byShortfall = Integer.compare(b.allotment - b.active, a.allotment - a.active);
        if (byShortfall != 0) {
            return byShortfall;
        }
        return Integer.compare(b.queued(), a.queued());
    };

    private final Collection<Partition> partitions;

    NextPartitionChooser(Collection<Partition> partitions) {
        this.partitions = partitions;
    }

    Partition choose(Partition lastServed) {
        Partition starved = starved();
        if (starved != null && lastServed != null && starved != lastServed && lastServed.active >= 1
                && hasMoreThanItsShare(lastServed)) {
            return starved;
        }
        if (lastServed != null && lastServed.hasWork() && lastServed.hasRoom()) {
            return lastServed;
        }
        return mostNeeded();
    }

    private Partition starved() {
        Partition best = null;
        for (Partition partition : partitions) {
            if (partition.active == 0 && partition.hasWork() && partition.hasRoom()
                    && (best == null || partition.queued() > best.queued())) {
                best = partition;
            }
        }
        return best;
    }

    private boolean hasMoreThanItsShare(Partition own) {
        long totalThreads = 0;
        int busyPartitions = 0;
        int ownThreads = own.active + 1;
        for (Partition partition : partitions) {
            int threads = partition == own ? ownThreads : partition.active;
            if (threads > 0) {
                totalThreads += threads;
                busyPartitions++;
            }
        }
        if ((long) ownThreads * busyPartitions > totalThreads) {
            return true;
        }
        for (Partition partition : partitions) {
            int threads = partition == own ? ownThreads : partition.active;
            if ((long) threads * busyPartitions > totalThreads) {
                return false;
            }
        }
        return true;
    }

    private Partition mostNeeded() {
        Partition best = null;
        for (Partition partition : partitions) {
            if (partition.hasWork() && partition.hasRoom()
                    && (best == null || MOST_NEEDED.compare(partition, best) < 0)) {
                best = partition;
            }
        }
        return best;
    }
}
