/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class AllotmentPlanner {

    static final int LIVE_CYCLES = 2;

    private final Collection<Partition> partitions;
    private final int minAllotment;
    private final int maxAllotment;
    private volatile int liveCycles = LIVE_CYCLES;

    AllotmentPlanner(Collection<Partition> partitions, int minAllotment, int maxAllotment) {
        this.partitions = partitions;
        this.minAllotment = minAllotment;
        this.maxAllotment = maxAllotment;
    }

    int liveCycles() {
        return liveCycles;
    }

    void setLiveCycles(int cycles) {
        this.liveCycles = Math.max(1, cycles);
    }

    int applyCycle(Map<String, Integer> steps, int poolCeiling, int currentPool, int maxPool) {
        int liveAllotments = 0;
        int livePartitions = 0;
        Map<String, Integer> grants = growthGrants(steps, Math.min(maxPool, poolCeiling));
        for (Partition partition : partitions) {
            int step = steps.getOrDefault(partition.key, 0);
            if (step > 0) {
                partition.allotment = Math.min(maxAllotment,
                        partition.allotment + grants.getOrDefault(partition.key, 0));
            } else if (step < 0) {
                partition.allotment = cutAllotment(partition, step);
            }
            partition.idleCycles = partition.taken != partition.takenAtLastCycle || partition.active > 0 ? 0
                    : partition.idleCycles + 1;
            partition.takenAtLastCycle = partition.taken;
            partition.saturated = partition.active >= partition.allotment;
            if (partition.live(liveCycles)) {
                liveAllotments += partition.allotment;
                livePartitions++;
            }
        }
        int desired = Math.max(1, Math.min(Math.min(maxPool, poolCeiling), liveAllotments));
        return nextPoolSize(currentPool, desired, livePartitions, poolCeiling);
    }

    int stepOne(Partition partition, int step, int cap) {
        if (step < 0) {
            partition.allotment = cutAllotment(partition, step);
        } else if (step > 0 && partition.saturated) {
            int granted = growthGrants(Map.of(partition.key, step), cap).getOrDefault(partition.key, 0);
            if (granted > 0) {
                partition.allotment = Math.min(maxAllotment, partition.allotment + granted);
                partition.saturated = partition.active >= partition.allotment;
            }
        }
        return partition.allotment;
    }

    static int nextPoolSize(int current, int desired, int livePartitions, int poolCeiling) {
        if (current == desired) {
            return current;
        }
        if (current > poolCeiling) {
            return desired;
        }
        int gap = Math.abs(desired - current);
        int step = Math.min(gap, (gap + Math.max(0, livePartitions) + 1) / 2);
        step = Math.max(1, step);
        return desired > current ? current + step : current - step;
    }

    private int cutAllotment(Partition partition, int step) {
        return Math.max(minAllotment, partition.allotment + step);
    }

    private int wanted(Partition partition, Map<String, Integer> steps) {
        return Math.min(steps.get(partition.key), maxAllotment - partition.allotment);
    }

    private Map<String, Integer> growthGrants(Map<String, Integer> steps, int cap) {
        int liveAllotments = 0;
        List<Partition> growers = new ArrayList<>();
        for (Partition partition : partitions) {
            if (partition.live(liveCycles)) {
                liveAllotments += partition.allotment;
            }
            if (steps.getOrDefault(partition.key, 0) > 0 && partition.saturated) {
                growers.add(partition);
            }
        }
        for (Partition partition : partitions) {
            int step = steps.getOrDefault(partition.key, 0);
            if (step < 0 && partition.live(liveCycles)) {
                liveAllotments -= partition.allotment - cutAllotment(partition, step);
            }
        }
        Map<String, Integer> grants = new HashMap<>();
        int requested = growers.stream().mapToInt(partition -> wanted(partition, steps)).sum();
        int headroom = Math.max(0, cap - liveAllotments);
        if (requested <= headroom) {
            growers.forEach(partition -> grants.put(partition.key, steps.get(partition.key)));
            return grants;
        }
        for (int left = headroom; left > 0; left--) {
            Partition smallest = null;
            for (Partition partition : growers) {
                int granted = grants.getOrDefault(partition.key, 0);
                if (granted < wanted(partition, steps) && (smallest == null
                        || partition.allotment + granted < smallest.allotment + grants.getOrDefault(smallest.key, 0))) {
                    smallest = partition;
                }
            }
            if (smallest == null) {
                break;
            }
            grants.merge(smallest.key, 1, Integer::sum);
        }
        return grants;
    }
}
