/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class PartitionInterleave {

    private PartitionInterleave() {
    }

    static <T> List<T> order(List<T> rows, Function<T, String> taskType, Function<T, String> partitionKey) {
        Map<String, Deque<T>> groups = new LinkedHashMap<>();
        for (T row : rows) {
            groups.computeIfAbsent(taskType.apply(row) + '\u0000' + partitionKey.apply(row), k -> new ArrayDeque<>())
                    .add(row);
        }
        if (groups.size() <= 1) {
            return rows;
        }
        List<Deque<T>> queues = new ArrayList<>(groups.values());
        List<T> out = new ArrayList<>(rows.size());
        while (out.size() < rows.size()) {
            for (Deque<T> q : queues) {
                T next = q.pollFirst();
                if (next != null) {
                    out.add(next);
                }
            }
        }
        return out;
    }
}
