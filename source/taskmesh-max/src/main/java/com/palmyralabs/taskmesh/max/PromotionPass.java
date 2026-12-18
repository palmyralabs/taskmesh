/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.util.TreeMap;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
final class PromotionPass {

    static final int COMMIT_CHUNK = 512;
    static final int FILTERED_RUNS = 6;

    private final TmTaskRepository taskRepository;
    private final TransactionTemplate tx;
    private final PromotionChunkWriter writer;

    PromotionPass(TmTaskRepository taskRepository, TransactionTemplate tx, PromotionChunkWriter writer) {
        this.taskRepository = taskRepository;
        this.tx = tx;
        this.writer = writer;
    }

    int run(String taskType, PromotionTargets targets, int high, int limit, Instant now,
            Supplier<Map<String, Long>> recount) {
        int total = 0;
        int chunkNo = 0;
        boolean excludedAny = false;
        for (int run = 0; run < FILTERED_RUNS; run++) {
            int want = (int) Math.min(Math.min(COMMIT_CHUNK, limit - total), high - targets.counted());
            if (want <= 0) {
                return total;
            }
            Set<String> excluded = targets.excluded();
            excludedAny |= !targets.full().isEmpty();
            List<TmTaskEntity> rows = select(taskType, excluded, want);
            if (rows.isEmpty()) {
                break;
            }
            List<TmTaskEntity> kept = keepUpTo(rows, want, p -> targets.room(p));
            excludedAny |= kept.size() < rows.size();
            int won = write(taskType, kept, marker(now, chunkNo++), targets, recount);
            total += won;
            if (log.isDebugEnabled()) {
                log.debug("promotion run {}: want {}, excluded {}, selected {}, kept {}, won {}, counted {}", run + 1,
                        want, excluded, byPartition(rows), byPartition(kept), won, targets.counted());
            }
            if (rows.size() < want && won == kept.size()) {
                break;
            }
        }
        int room = (int) Math.min(Math.min(COMMIT_CHUNK, limit - total), high - targets.raw());
        if (excludedAny && room > 0) {
            List<TmTaskEntity> rows = select(taskType, targets.held(), room);
            List<TmTaskEntity> kept = evenly(rows, room);
            total += write(taskType, kept, marker(now, chunkNo), targets, recount);
            log.debug("promotion run 7: room {}, selected {}, kept {}", room, byPartition(rows), byPartition(kept));
        }
        return total;
    }

    private static Map<String, Integer> byPartition(List<TmTaskEntity> rows) {
        Map<String, Integer> out = new TreeMap<>();
        rows.forEach(r -> out.merge(r.getPartitionKey(), 1, Integer::sum));
        return out;
    }

    private List<TmTaskEntity> select(String taskType, Set<String> excluded, int n) {
        List<TmTaskEntity> rows = tx
                .execute(status -> excluded.isEmpty() ? taskRepository.findUnpromoted(taskType, PageRequest.of(0, n))
                        : taskRepository.findUnpromotedExcluding(taskType, excluded, PageRequest.of(0, n)));
        return rows == null ? List.of() : rows;
    }

    static Instant marker(Instant now, int chunkNo) {
        return now.plus((long) chunkNo * COMMIT_CHUNK, ChronoUnit.MICROS);
    }

    private int write(String taskType, List<TmTaskEntity> selected, Instant marker, PromotionTargets targets,
            Supplier<Map<String, Long>> recount) {
        if (selected.isEmpty()) {
            return 0;
        }
        List<TmTaskEntity> rows = PartitionInterleave.order(selected, TmTaskEntity::getTaskType,
                TmTaskEntity::getPartitionKey);
        Integer result = tx.execute(status -> writer.write(taskType, rows, marker));
        int won = result == null ? 0 : result;
        if (won == rows.size()) {
            Map<String, Integer> perPartition = new HashMap<>();
            rows.forEach(r -> perPartition.merge(r.getPartitionKey(), 1, Integer::sum));
            perPartition.forEach(targets::added);
        } else if (won > 0) {
            Map<String, Long> measured = recount.get();
            if (measured != null) {
                targets.refresh(measured);
            }
        }
        return won;
    }

    static List<TmTaskEntity> keepUpTo(List<TmTaskEntity> rows, int limit, ToLongFunction<String> room) {
        Map<String, Long> taken = new HashMap<>();
        List<TmTaskEntity> kept = new ArrayList<>(Math.min(rows.size(), limit));
        for (TmTaskEntity r : rows) {
            if (kept.size() >= limit) {
                break;
            }
            long n = taken.getOrDefault(r.getPartitionKey(), 0L);
            if (n < room.applyAsLong(r.getPartitionKey())) {
                kept.add(r);
                taken.put(r.getPartitionKey(), n + 1);
            }
        }
        return kept;
    }

    static List<TmTaskEntity> evenly(List<TmTaskEntity> rows, int limit) {
        long partitions = rows.stream().map(TmTaskEntity::getPartitionKey).distinct().count();
        long share = partitions == 0 ? 0 : (long) Math.ceil((double) limit / partitions);
        List<TmTaskEntity> kept = keepUpTo(rows, limit, p -> share);
        if (kept.size() < limit) {
            List<TmTaskEntity> rest = new ArrayList<>(rows);
            rest.removeAll(kept);
            for (TmTaskEntity r : rest) {
                if (kept.size() >= limit) {
                    break;
                }
                kept.add(r);
            }
        }
        return kept;
    }
}
