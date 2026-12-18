/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

final class PromotionTargets {

    static final int FLOOR = 8;

    private final Map<String, Long> inFlight;
    private final Map<String, Long> target = new HashMap<>();
    private final Set<String> held;
    private final String taskType;

    PromotionTargets(String taskType, Map<String, Long> inFlight, PartitionDrainRates rates, double horizonSeconds,
            Set<String> held) {
        this.taskType = taskType;
        this.inFlight = new HashMap<>(inFlight);
        this.held = held;
        for (String key : inFlight.keySet()) {
            OptionalDouble r = rates.rate(key);
            if (r.isEmpty()) {
                continue;
            }
            target.put(key, Math.max(FLOOR, (long) Math.ceil(r.getAsDouble() * horizonSeconds)));
        }
    }

    private static String[] split(String key) {
        int sep = key.indexOf('\u0000');
        return new String[] { key.substring(0, sep), key.substring(sep + 1) };
    }

    private String key(String partition) {
        return PartitionDrainRates.key(taskType, partition);
    }

    long raw() {
        return inFlight.values().stream().mapToLong(Long::longValue).sum();
    }

    long counted() {
        long n = 0;
        for (Map.Entry<String, Long> e : inFlight.entrySet()) {
            Long t = target.get(e.getKey());
            n += t == null ? e.getValue() : Math.min(e.getValue(), t);
        }
        return n;
    }

    Set<String> excluded() {
        Set<String> out = new HashSet<>(held);
        out.addAll(full());
        return out;
    }

    Set<String> held() {
        return held;
    }

    Set<String> full() {
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Long> e : target.entrySet()) {
            String[] tp = split(e.getKey());
            if (tp[0].equals(taskType) && inFlight.getOrDefault(e.getKey(), 0L) >= e.getValue()) {
                out.add(tp[1]);
            }
        }
        return out;
    }

    long room(String partition) {
        Long t = target.get(key(partition));
        return t == null ? Long.MAX_VALUE : Math.max(0, t - inFlight.getOrDefault(key(partition), 0L));
    }

    void refresh(Map<String, Long> measured) {
        inFlight.clear();
        inFlight.putAll(measured);
    }

    void added(String partition, int rows) {
        inFlight.merge(key(partition), (long) rows, Long::sum);
    }
}
