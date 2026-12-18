/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.api.PartitionHoldFilter;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import java.util.Set;
import com.palmyralabs.taskmesh.max.jpa.entity.PartitionedTaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.entity.TmInFlightEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.DuplicateEnqueueException;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.engine.AbstractTaskLedger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
@RequiredArgsConstructor
public class PartitionedTaskLedger extends AbstractTaskLedger {

    static final String RETRY_BUDGET_EXHAUSTED = "RETRY_BUDGET_EXHAUSTED";

    private final TmTaskRepository taskRepository;
    private final TmInFlightRepository inFlightRepository;
    private final TransactionTemplate transactionTemplate;
    private final NodeInfoProvider nodeInfoProvider;
    private final RetryPolicy retryPolicy;
    private final Duration leaseDuration;
    private final Duration reclaimWindow;
    private final Duration affinityWindow;
    private final Duration claimTimeout;
    private final Duration reservationWindow;
    private final RateLimitedLog holdFilterFailures = new RateLimitedLog(log);

    private volatile PartitionHoldFilter holdFilter = PartitionHoldFilter.NONE;

    private volatile List<String> taskTypes = List.of();

    public void setTaskTypes(java.util.Collection<String> taskTypes) {
        this.taskTypes = taskTypes == null ? List.of() : List.copyOf(taskTypes);
    }

    public void setPartitionHoldFilter(PartitionHoldFilter holdFilter) {
        this.holdFilter = holdFilter == null ? PartitionHoldFilter.NONE : holdFilter;
    }

    @Override
    public ClaimOutcome claim(TaskRef taskRef) {
        Instant now = Instant.now();
        int rows = inFlightRepository.claim(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(), now,
                now.minus(reclaimWindow), now.minus(reservationWindow), now.minus(affinityWindow),
                now.minus(claimTimeout), now.plus(leaseDuration));
        if (rows != 1) {
            return ClaimOutcome.LOST;
        }
        ClaimOutcome outcome = admitOrTerminate(taskRef);
        if (outcome == ClaimOutcome.WON) {
            drainRates.recordClaim(taskRef.taskType(), taskRef.partitionKey());
        }
        return outcome;
    }

    private final PartitionDrainRates drainRates = new PartitionDrainRates();

    private java.util.Collection<String> held() {
        PartitionHoldFilter filter = holdFilter;
        if (filter == PartitionHoldFilter.NONE) {
            return TmInFlightRepository.NOTHING_HELD;
        }
        Set<String> pairs = new java.util.HashSet<>();
        try {
            for (String type : taskTypes) {
                if (filter.hasExclusions(type)) {
                    for (String key : filter.excludedPartitionKeys(type)) {
                        pairs.add(type + "|" + key);
                    }
                }
            }
        } catch (RuntimeException e) {
            holdFilterFailures.warn("partition hold check failed; treating nothing as held", e);
            return TmInFlightRepository.NOTHING_HELD;
        }
        return pairs.isEmpty() ? TmInFlightRepository.NOTHING_HELD : pairs;
    }

    public Set<String> heldPartitionKeys() {
        PartitionHoldFilter filter = holdFilter;
        if (filter == PartitionHoldFilter.NONE) {
            return Set.of();
        }
        Set<String> keys = new java.util.HashSet<>();
        try {
            for (String type : taskTypes) {
                if (filter.hasExclusions(type)) {
                    keys.addAll(filter.excludedPartitionKeys(type));
                }
            }
        } catch (RuntimeException e) {
            holdFilterFailures.warn("partition hold check failed; treating nothing as held", e);
            return Set.of();
        }
        return keys;
    }

    public boolean isHeld(TaskRef taskRef) {
        try {
            PartitionHoldFilter filter = holdFilter;
            return filter.hasExclusions(taskRef.taskType())
                    && filter.excludedPartitionKeys(taskRef.taskType()).contains(taskRef.partitionKey());
        } catch (RuntimeException e) {
            holdFilterFailures.warn("partition hold check failed for {}; treating it as not held", taskRef, e);
            return false;
        }
    }

    private ClaimOutcome admitOrTerminate(TaskRef taskRef) {
        TmInFlightEntity hot = inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                .orElseThrow(() -> new IllegalStateException(
                        "tm_in_flight row missing for " + taskRef + " despite a won claim"));
        if (hot.getRetryCount() <= Math.min(hot.getMaxRetries(), retryPolicy.maxRetries())) {
            return ClaimOutcome.WON;
        }
        terminateExhausted(taskRef, hot);
        return ClaimOutcome.EXHAUSTED;
    }

    private void terminateExhausted(TaskRef taskRef, TmInFlightEntity hot) {
        Instant now = Instant.now();
        taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey(), TaskStatus.FAILED,
                hot.getAttemptCount(), hot.getRetryCount() - 1, hot.getMaxRetries(), RETRY_BUDGET_EXHAUSTED,
                "Retry budget exhausted with no reported outcome — the previous execution's node "
                        + "lost its lease or died without releasing",
                now);
        inFlightRepository.deleteByTaskTypeAndTaskId(taskRef.taskType(), taskRef.taskId());
    }

    @Override
    public RenewOutcome renew(TaskRef taskRef) {
        Instant now = Instant.now();
        int rows = inFlightRepository.renew(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(), now,
                now.plus(leaseDuration));
        return rows == 1 ? RenewOutcome.RENEWED : RenewOutcome.LOST;
    }

    @Override
    protected ReleaseOutcome completedRelease(TaskRef taskRef, ReleaseRequest request) {
        return terminalRelease(taskRef, TaskStatus.COMPLETED, request);
    }

    @Override
    protected ReleaseOutcome failedRelease(TaskRef taskRef, ReleaseRequest request) {
        return terminalRelease(taskRef, TaskStatus.FAILED, request);
    }

    private ReleaseOutcome terminalRelease(TaskRef taskRef, TaskStatus terminalStatus, ReleaseRequest request) {
        TmInFlightEntity hot = inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                .orElse(null);
        int deleted = inFlightRepository.deleteOwned(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId());
        if (deleted == 0 || hot == null) {
            return ReleaseOutcome.LOST_OWNERSHIP;
        }
        taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey(), terminalStatus,
                hot.getAttemptCount(), hot.getRetryCount(), hot.getMaxRetries(), request.reasonCode(),
                request.errorSummary(), Instant.now());
        return ReleaseOutcome.OK;
    }

    @Override
    protected ReleaseOutcome retryRelease(TaskRef taskRef, ReleaseRequest request) {
        Instant now = Instant.now();
        int fenced = inFlightRepository.markReleased(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(),
                now);
        if (fenced == 0) {
            return ReleaseOutcome.LOST_OWNERSHIP;
        }

        TmInFlightEntity hot = inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                .orElseThrow(() -> new IllegalStateException(
                        "tm_in_flight row missing for " + taskRef + " despite a fenced hot-row release"));
        int nextRetry = hot.getRetryCount() + 1;
        int effectiveMaxRetries = Math.min(hot.getMaxRetries(), retryPolicy.maxRetries());

        if (nextRetry > effectiveMaxRetries) {
            taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey(),
                    TaskStatus.FAILED, hot.getAttemptCount(), hot.getRetryCount(), hot.getMaxRetries(),
                    request.reasonCode(), request.errorSummary(), now);
            inFlightRepository.deleteByTaskTypeAndTaskId(taskRef.taskType(), taskRef.taskId());
            return ReleaseOutcome.EXHAUSTED;
        }

        hot.setNextRetryAt(retryPolicy.nextRetryAt(nextRetry));
        hot.setUpdatedAt(now);
        inFlightRepository.save(hot);
        return ReleaseOutcome.OK;
    }

    @Override
    protected ReleaseOutcome yieldRelease(TaskRef taskRef, Instant claimableAt) {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        int fenced = inFlightRepository.markYielded(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(),
                now, claimableAt != null ? claimableAt : now);
        return fenced == 1 ? ReleaseOutcome.OK : ReleaseOutcome.LOST_OWNERSHIP;
    }

    @Override
    public List<TaskRef> pullPending(Instant now, int limit) {
        return inFlightRepository.findClaimable(nodeInfoProvider.nodeId(), now, now.minus(reservationWindow),
                now.minus(affinityWindow), now.minus(claimTimeout), held(), PageRequest.of(0, limit));
    }

    public List<TaskRef> pullPendingInPartition(Instant now, String partitionKey, int limit) {
        return inFlightRepository.findClaimableInPartition(nodeInfoProvider.nodeId(), now, now.minus(reservationWindow),
                now.minus(affinityWindow), now.minus(claimTimeout), partitionKey, held(),
                PageRequest.of(0, Math.max(1, limit)));
    }

    public List<TaskRef> pullPendingExcludingPartitions(Instant now, java.util.Collection<String> excluded, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, limit));
        return excluded.isEmpty()
                ? inFlightRepository.findClaimable(nodeInfoProvider.nodeId(), now, now.minus(reservationWindow),
                        now.minus(affinityWindow), now.minus(claimTimeout), held(), page)
                : inFlightRepository.findClaimableNotInPartitions(nodeInfoProvider.nodeId(), now,
                        now.minus(reservationWindow), now.minus(affinityWindow), now.minus(claimTimeout), excluded,
                        held(), page);
    }

    public long countClaimable(Instant now) {
        return inFlightRepository.countClaimable(nodeInfoProvider.nodeId(), now, now.minus(reservationWindow),
                now.minus(affinityWindow), now.minus(claimTimeout), held());
    }

    public Map<String, Long> countClaimableByPartition(Instant now) {
        Map<String, Long> out = new HashMap<>();
        for (Object[] row : inFlightRepository.countClaimableByPartition(nodeInfoProvider.nodeId(), now,
                now.minus(reservationWindow), now.minus(affinityWindow), now.minus(claimTimeout), held())) {
            out.put(PartitionDrainRates.key((String) row[0], (String) row[1]), ((Number) row[2]).longValue());
        }
        return out;
    }

    PartitionDrainRates drainRates() {
        return drainRates;
    }

    @Override
    public AttemptCounters counters(TaskRef taskRef) {
        return inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                .map(hot -> new AttemptCounters(hot.getAttemptCount(), hot.getRetryCount()))
                .orElseGet(() -> taskRepository
                        .findById(new PartitionedTaskId(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey()))
                        .map(cold -> new AttemptCounters(cold.getAttemptCount(), cold.getRetryCount()))
                        .orElse(AttemptCounters.NONE));
    }

    @Override
    public void rerun(TaskRef taskRef) {
        if (taskRef.partitionKey() == null) {
            throw new IllegalArgumentException("partitionKey is required for taskmesh-max: " + taskRef);
        }
        transactionTemplate.executeWithoutResult(status -> {
            PartitionedTaskId id = new PartitionedTaskId(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey());
            TmTaskEntity existing = taskRepository.findById(id).orElse(null);
            if (existing == null) {
                return;
            }
            TaskId hotId = new TaskId(taskRef.taskType(), taskRef.taskId());
            inFlightRepository.findById(hotId).ifPresent(hotRow -> {
                throw new IllegalStateException(
                        "Cannot rerun " + taskRef + " — a hot row already exists (status " + hotRow.getStatus()
                                + ", node '" + hotRow.getNodeId() + "'). rerun() only resurrects a task whose hot row "
                                + "was deleted by a terminal outcome; a still-live task doesn't need it — if it's "
                                + "genuinely stuck, the ordinary claim/lease recovery path will pick it back up.");
            });
            inFlightRepository.deleteByTaskTypeAndTaskId(taskRef.taskType(), taskRef.taskId());
            inFlightRepository.save(TmTaskEntities.newReservedRow(taskRef, nodeInfoProvider.nodeId(),
                    existing.getAttemptCount() + 1, TmTaskEntities.NO_EXECUTION_YET));
            taskRepository.forceRequeue(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey(), Instant.now());
        });
    }

    @Override
    public void enqueue(TaskRef taskRef) {
        if (taskRef.partitionKey() == null) {
            throw new IllegalArgumentException("partitionKey is required for taskmesh-max: " + taskRef);
        }
        try {
            PartitionedTaskId id = new PartitionedTaskId(taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey());
            if (taskRepository.findById(id).isEmpty()) {
                taskRepository.save(TmTaskEntities.newQueuedRow(taskRef));
            }
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateEnqueueException(taskRef, e);
        }
    }
}
