/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;

import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
final class PartitionedPoller {

    static final int DEDICATED_QUERIES = 4;
    static final int QUERIES_PER_POLL = DEDICATED_QUERIES + 1;
    static final double DRAIN_FRACTION = 0.5;

    interface ClaimableSource {
        List<TaskRef> inPartition(Instant now, String partitionKey, int limit);

        List<TaskRef> excluding(Instant now, Collection<String> partitionKeys, int limit);

        default boolean isHeld(TaskRef taskRef) {
            return false;
        }
    }

    private final PartitionedExecutionQueue queue;
    private final ClaimableSource source;
    private final double coldTaskSeconds;
    private final double horizonSeconds;
    private final long pollMinMillis;
    private final long pollMaxMillis;
    private final String nodeId;
    private final PartitionRates rates;
    private final Queue<String> forgotten = new ConcurrentLinkedQueue<>();

    PartitionedPoller(PartitionedExecutionQueue queue, ClaimableSource source, double coldTaskSeconds,
            double horizonSeconds, long pollMinMillis, long pollMaxMillis, String nodeId) {
        this.queue = queue;
        this.source = source;
        this.coldTaskSeconds = Math.max(0.001, coldTaskSeconds);
        this.horizonSeconds = Math.max(1, horizonSeconds);
        this.pollMinMillis = Math.max(1, pollMinMillis);
        this.pollMaxMillis = Math.max(this.pollMinMillis, pollMaxMillis);
        this.nodeId = nodeId;
        this.rates = new PartitionRates(this.coldTaskSeconds);
    }

    long poll(Instant now, long nanoTime, Predicate<TaskRef> submit) {
        dropForgottenRates();
        List<PartitionSnapshot> parts = queue.snapshot();
        rates.sample(parts, nanoTime);

        int queuedTotal = parts.stream().mapToInt(PartitionSnapshot::queued).sum();
        int globalRoom = queue.depth() - queuedTotal;
        if (globalRoom <= 0) {
            return nextDelay(0);
        }

        int knownRoom = Math.max(0, globalRoom - discoveryReserve());
        Map<String, Integer> want = wants(parts, knownRoom);
        Map<String, PartitionSnapshot> byKey = new HashMap<>();
        parts.forEach(p -> byKey.put(p.partitionKey(), p));

        List<String> dedicated = new ArrayList<>();
        want.entrySet().stream().filter(e -> e.getValue() > 0 && !rates.isExhausted(e.getKey(), nanoTime))
                .sorted(Comparator.<Map.Entry<String, Integer>>comparingDouble(
                        e -> queuedSeconds(byKey.get(e.getKey())))
                        .thenComparing(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())))
                .limit(DEDICATED_QUERIES).forEach(e -> dedicated.add(e.getKey()));

        int accepted = 0;
        int queries = 0;
        Map<String, Integer> received = new HashMap<>();
        for (String key : dedicated) {
            if (accepted >= knownRoom) {
                break;
            }
            PartitionSnapshot p = byKey.get(key);
            int held = p.queued() + p.active();
            int limit = held + Math.min(want.get(key), knownRoom - accepted);
            List<TaskRef> rows = source.inPartition(now, key, limit);
            queries++;
            int got = submitAll(rows, submit, received);
            accepted += got;
            if (rows.size() < limit) {
                rates.markExhausted(key, nanoTime);
            }
        }

        boolean hidden = false;
        Set<String> excluded = new HashSet<>(dedicated);
        for (PartitionSnapshot p : parts) {
            String k = p.partitionKey();
            if (want.getOrDefault(k, 0) == 0 && !rates.isExhausted(k, nanoTime)) {
                excluded.add(k);
            }
        }
        Map<String, Integer> seen = new HashMap<>();
        while (accepted < globalRoom && queries < QUERIES_PER_POLL) {
            int room = globalRoom - accepted;
            int heldIncluded = parts.stream().filter(p -> !excluded.contains(p.partitionKey()))
                    .mapToInt(p -> p.queued() + p.active()).sum();
            int limit = room + heldIncluded;
            List<TaskRef> rows = source.excluding(now, excluded, limit);
            queries++;
            Set<String> cut = new HashSet<>();
            List<TaskRef> keep = new ArrayList<>();
            for (TaskRef row : rows) {
                String k = key(row);
                if (seen.merge(k, 1, Integer::sum) > shareCap(k, byKey, want)) {
                    cut.add(k);
                    continue;
                }
                keep.add(row);
                rates.clearExhaustedIfKnown(k, nanoTime);
            }
            accepted += submitAll(keep, submit, received);
            hidden = !cut.isEmpty() && rows.size() >= limit;
            if (!hidden) {
                break;
            }
            rows.forEach(r -> excluded.add(key(r)));
        }

        long delay = hidden ? pollMinMillis : nextDelay(accepted);
        if (log.isDebugEnabled()) {
            log.debug(
                    "partitioned poll on {}: room {}, want {}, dedicated {}, received {}, queries {}{}, next in {} ms",
                    nodeId, globalRoom, want, dedicated, received, queries, hidden ? ", more hidden" : "", delay);
        }
        return delay;
    }

    private int shareCap(String key, Map<String, PartitionSnapshot> byKey, Map<String, Integer> want) {
        PartitionSnapshot p = byKey.get(key);
        if (p == null) {
            return coldWant();
        }
        return p.queued() + p.active() + Math.max(want.getOrDefault(key, 0), 0);
    }

    private double queuedSeconds(PartitionSnapshot p) {
        return p.queued() / (perThreadRate(p.partitionKey()) * Math.max(1, p.allotment()));
    }

    int discoveryReserve() {
        return Math.min(coldWant(), queue.depth() / 4);
    }

    int coldWant() {
        return (int) Math.max(1, Math.ceil(queue.initialAllotment() * horizonSeconds / coldTaskSeconds));
    }

    private int submitAll(List<TaskRef> rows, Predicate<TaskRef> submit, Map<String, Integer> received) {
        int got = 0;
        for (TaskRef row : rows) {
            if (submit.test(row)) {
                got++;
                received.merge(key(row), 1, Integer::sum);
            }
        }
        return got;
    }

    private static String key(TaskRef row) {
        return row.partitionKey() == null ? PartitionedTask.NO_PARTITION : row.partitionKey();
    }

    double perThreadRate(String key) {
        return rates.perThread(key);
    }

    void forget(String key) {
        forgotten.add(key);
    }

    private void dropForgottenRates() {
        for (String key = forgotten.poll(); key != null; key = forgotten.poll()) {
            rates.forget(key);
        }
    }

    Map<String, Integer> wants(List<PartitionSnapshot> parts, int globalRoom) {
        Map<String, Integer> want = new HashMap<>();
        long total = 0;
        for (PartitionSnapshot p : parts) {
            double target = perThreadRate(p.partitionKey()) * p.allotment() * horizonSeconds;
            int w = (int) Math.max(0, Math.min(queue.depth() - p.queued(), Math.ceil(target) - p.queued()));
            want.put(p.partitionKey(), w);
            total += w;
        }
        if (total > globalRoom) {
            double scale = (double) globalRoom / total;
            for (PartitionSnapshot p : parts) {
                int w = want.get(p.partitionKey());
                if (w > 0) {
                    int scaled = (int) Math.ceil(w * scale);
                    want.put(p.partitionKey(), p.queued() == 0 ? Math.max(1, scaled) : scaled);
                }
            }
        }
        return want;
    }

    private long nextDelay(int acceptedThisCycle) {
        double soonest = Double.MAX_VALUE;
        for (PartitionSnapshot p : queue.snapshot()) {
            if (p.queued() == 0) {
                continue;
            }
            double drain = perThreadRate(p.partitionKey()) * Math.max(1, p.active());
            soonest = Math.min(soonest, p.queued() / drain * DRAIN_FRACTION);
        }
        long millis;
        if (soonest == Double.MAX_VALUE) {
            millis = acceptedThisCycle > 0 ? pollMinMillis : pollMaxMillis;
        } else {
            millis = (long) (soonest * 1000);
        }
        return Math.max(pollMinMillis, Math.min(pollMaxMillis, millis));
    }
}
