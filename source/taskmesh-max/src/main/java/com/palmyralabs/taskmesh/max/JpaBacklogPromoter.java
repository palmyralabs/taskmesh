/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.PartitionHoldFilter;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
public class JpaBacklogPromoter implements BacklogPromoter {

    private final RateLimitedLog holdFilterFailures = new RateLimitedLog(log);

    private final TmTaskRepository taskRepository;
    private final TmInFlightRepository inFlightRepository;
    private final TransactionTemplate transactionTemplate;
    private final PartitionedTaskLedger taskLedger;
    static final double DEFAULT_HORIZON_SECONDS = InFlightWindow.LOW_HORIZON_SECONDS * InFlightWindow.HIGH_FACTOR;
    private final int lowWatermark;
    private final int highWatermark;
    private final InFlightWindow window;
    private final PromotionChunkWriter writer;
    private final PromotionPass pass;
    private volatile PartitionHoldFilter holdFilter = PartitionHoldFilter.NONE;

    public JpaBacklogPromoter(TmTaskRepository taskRepository, TmInFlightRepository inFlightRepository,
            TransactionTemplate transactionTemplate, PartitionedTaskLedger taskLedger, String nodeId, int lowWatermark,
            int highWatermark) {
        this(taskRepository, inFlightRepository, transactionTemplate, taskLedger, nodeId, lowWatermark, highWatermark,
                false, 5, 95);
    }

    public JpaBacklogPromoter(TmTaskRepository taskRepository, TmInFlightRepository inFlightRepository,
            TransactionTemplate transactionTemplate, PartitionedTaskLedger taskLedger, String nodeId, int lowWatermark,
            int highWatermark, boolean adaptiveWindow, long promotionIntervalSeconds, int regularQueueCapacity) {
        if (lowWatermark <= 0) {
            throw new IllegalArgumentException("lowWatermark must be positive, was " + lowWatermark);
        }
        if (highWatermark < lowWatermark) {
            throw new IllegalArgumentException(
                    "highWatermark (" + highWatermark + ") must be >= lowWatermark (" + lowWatermark + ")");
        }
        this.taskRepository = taskRepository;
        this.inFlightRepository = inFlightRepository;
        this.transactionTemplate = transactionTemplate;
        this.taskLedger = Objects.requireNonNull(taskLedger, "taskLedger is required to measure the in-flight window");
        this.lowWatermark = lowWatermark;
        this.highWatermark = highWatermark;
        this.window = adaptiveWindow ? new InFlightWindow(promotionIntervalSeconds, regularQueueCapacity, nodeId)
                : null;
        this.writer = new PromotionChunkWriter(taskRepository, inFlightRepository, nodeId, window);
        this.pass = new PromotionPass(taskRepository, transactionTemplate, writer);
    }

    public void setPartitionHoldFilter(PartitionHoldFilter holdFilter) {
        this.holdFilter = holdFilter == null ? PartitionHoldFilter.NONE : holdFilter;
    }

    @Override
    public void onEnqueue(TaskRef taskRef, String nodeId) {
    }

    @Override
    public void onPriorityEnqueue(TaskRef taskRef, String nodeId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Set<String> partitionKeys = Set.of(taskRef.partitionKey());
        List<String> ids = List.of(taskRef.taskId());
        if (taskRepository.stampPromoted(taskRef.taskType(), partitionKeys, ids, now) == 0) {
            return;
        }
        int inserted = inFlightRepository.insertPromotedSlice(taskRef.taskType(), partitionKeys, ids, now, nodeId,
                TmTaskEntities.UNBOUNDED_MAX_RETRIES);
        if (window != null) {
            window.promoted(inserted);
        }
        log.debug("Priority-promoted {} for node {}", taskRef, nodeId);
    }

    @Override
    public int promote(String taskType, Instant rawNow, int limit) {
        Set<String> held;
        try {
            PartitionHoldFilter filter = holdFilter;
            held = filter.hasExclusions(taskType) ? filter.excludedPartitionKeys(taskType) : Set.of();
        } catch (RuntimeException e) {
            holdFilterFailures.warn("partition hold check failed for {}; skipping this promotion cycle", taskType, e);
            return 0;
        }
        Instant now = rawNow.truncatedTo(ChronoUnit.MICROS);
        Map<String, Long> inFlight = transactionTemplate.execute(status -> taskLedger.countClaimableByPartition(now));
        if (inFlight == null) {
            return 0;
        }
        long raw = inFlight.values().stream().mapToLong(Long::longValue).sum();
        int low = lowWatermark;
        int high = highWatermark;
        if (window != null) {
            window.observe(raw, System.nanoTime());
            low = window.low();
            high = window.high();
        }
        taskLedger.drainRates().tick(System.nanoTime(), inFlight.keySet());
        double horizon = window != null ? window.highSeconds() : DEFAULT_HORIZON_SECONDS;
        PromotionTargets targets = new PromotionTargets(taskType, inFlight, taskLedger.drainRates(), horizon,
                held == null ? Set.of() : held);
        if (targets.counted() >= low) {
            return 0;
        }
        try {
            return pass.run(taskType, targets, high, limit, now,
                    () -> transactionTemplate.execute(status -> taskLedger.countClaimableByPartition(now)));
        } catch (DataIntegrityViolationException lostRace) {
            log.debug("Promotion of {} lost the race with a peer node; the winner's rows stand", taskType, lostRace);
            return 0;
        }
    }
}
