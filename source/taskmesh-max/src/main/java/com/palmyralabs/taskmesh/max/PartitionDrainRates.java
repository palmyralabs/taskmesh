/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.util.HashSet;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

final class PartitionDrainRates {

    static final double ALPHA = 0.3;
    static final int WARMUP_TICKS = 2;

    private final Map<String, LongAdder> claims = new ConcurrentHashMap<>();
    private final Map<String, Double> rates = new ConcurrentHashMap<>();
    private final Map<String, Integer> ticks = new ConcurrentHashMap<>();
    private long lastTickNanos = -1;

    static String key(String taskType, String partitionKey) {
        return taskType + '\u0000' + partitionKey;
    }

    void recordClaim(String taskType, String partitionKey) {
        claims.computeIfAbsent(key(taskType, partitionKey), k -> new LongAdder()).increment();
    }

    synchronized void tick(long nowNanos, Set<String> inFlight) {
        if (lastTickNanos < 0) {
            lastTickNanos = nowNanos;
            claims.values().forEach(LongAdder::reset);
            inFlight.forEach(k -> ticks.putIfAbsent(k, 0));
            return;
        }
        double seconds = (nowNanos - lastTickNanos) / 1e9;
        if (seconds < 0.001) {
            return;
        }
        lastTickNanos = nowNanos;
        Set<String> keys = new HashSet<>(inFlight);
        keys.addAll(claims.keySet());
        keys.addAll(rates.keySet());
        for (String k : keys) {
            LongAdder adder = claims.get(k);
            long n = adder == null ? 0 : adder.sumThenReset();
            if (n == 0 && !inFlight.contains(k)) {
                forget(k);
                continue;
            }
            double raw = n / seconds;
            Double previous = rates.get(k);
            rates.put(k, previous == null ? raw : ALPHA * raw + (1 - ALPHA) * previous);
            ticks.merge(k, 1, Integer::sum);
        }
    }

    private void forget(String key) {
        claims.remove(key);
        rates.remove(key);
        ticks.remove(key);
    }

    OptionalDouble rate(String key) {
        Double r = rates.get(key);
        Integer t = ticks.get(key);
        return r == null || t == null || t < WARMUP_TICKS ? OptionalDouble.empty() : OptionalDouble.of(r);
    }
}
