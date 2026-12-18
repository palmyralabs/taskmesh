/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.simple.entity.TaskId;
import com.palmyralabs.taskmesh.simple.entity.TaskStatus;
import com.palmyralabs.taskmesh.simple.entity.TmInFlightEntity;
import com.palmyralabs.taskmesh.simple.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.simple.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.simple.repository.TmTaskRepository;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@RequiredArgsConstructor
public class MultiNodeTaskLedger extends AbstractTaskLedger {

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

    @Override
    public ClaimOutcome claim(TaskRef taskRef) {
        Instant now = Instant.now();
        int rows = inFlightRepository.claimMultiNode(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(),
                now, now.minus(reclaimWindow), now.minus(reservationWindow), now.minus(affinityWindow),
                now.minus(claimTimeout), now.plus(leaseDuration));
        if (rows != 1) {
            return ClaimOutcome.LOST;
        }
        return admitOrTerminate(taskRef);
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
        taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), TaskStatus.FAILED, hot.getAttemptCount(),
                hot.getRetryCount() - 1, hot.getMaxRetries(), RETRY_BUDGET_EXHAUSTED,
                "Retry budget exhausted with no reported outcome — the previous execution's node "
                        + "lost its lease or died without releasing",
                Instant.now());
        inFlightRepository.deleteByTaskTypeAndTaskId(taskRef.taskType(), taskRef.taskId());
    }

    @Override
    public RenewOutcome renew(TaskRef taskRef) {
        Instant now = Instant.now();
        int rows = inFlightRepository.renewMultiNode(taskRef.taskType(), taskRef.taskId(), nodeInfoProvider.nodeId(),
                now, now.plus(leaseDuration));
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
        taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), terminalStatus, hot.getAttemptCount(),
                hot.getRetryCount(), hot.getMaxRetries(), request.reasonCode(), request.errorSummary(), Instant.now());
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
            taskRepository.terminalUpdate(taskRef.taskType(), taskRef.taskId(), TaskStatus.FAILED,
                    hot.getAttemptCount(), hot.getRetryCount(), hot.getMaxRetries(), request.reasonCode(),
                    request.errorSummary(), now);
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
        return inFlightRepository.findClaimableMultiNode(nodeInfoProvider.nodeId(), now, now.minus(reservationWindow),
                now.minus(affinityWindow), now.minus(claimTimeout), PageRequest.of(0, limit));
    }

    @Override
    public AttemptCounters counters(TaskRef taskRef) {
        return inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                .map(hot -> new AttemptCounters(hot.getAttemptCount(), hot.getRetryCount()))
                .orElseGet(() -> taskRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId()))
                        .map(cold -> new AttemptCounters(cold.getAttemptCount(), cold.getRetryCount()))
                        .orElse(AttemptCounters.NONE));
    }

    @Override
    public void rerun(TaskRef taskRef) {
        transactionTemplate.executeWithoutResult(status -> {
            TaskId id = new TaskId(taskRef.taskType(), taskRef.taskId());
            TmTaskEntity existing = taskRepository.findById(id).orElse(null);
            if (existing == null) {
                return;
            }
            inFlightRepository.findById(id).ifPresent(hotRow -> {
                throw new IllegalStateException(
                        "Cannot rerun " + taskRef + " — a hot row already exists (status " + hotRow.getStatus()
                                + ", node '" + hotRow.getNodeId() + "'). rerun() only resurrects a task whose hot row "
                                + "was deleted by a terminal outcome; a still-live task doesn't need it — if it's "
                                + "genuinely stuck, the ordinary claim/lease recovery path will pick it back up.");
            });
            inFlightRepository.deleteByTaskTypeAndTaskId(taskRef.taskType(), taskRef.taskId());
            inFlightRepository.save(TmTaskEntities.newReservedRow(taskRef, nodeInfoProvider.nodeId(),
                    existing.getAttemptCount() + 1, TmTaskEntities.NO_EXECUTION_YET));
            taskRepository.forceRequeue(taskRef.taskType(), taskRef.taskId(), Instant.now());
        });
    }

    @Override
    public void enqueue(TaskRef taskRef) {
        try {
            TaskId id = new TaskId(taskRef.taskType(), taskRef.taskId());
            if (taskRepository.findById(id).isEmpty()) {
                inFlightRepository.save(TmTaskEntities.newReservedRow(taskRef, nodeInfoProvider.nodeId(), 1,
                        TmTaskEntities.NO_EXECUTION_YET));
                taskRepository.save(TmTaskEntities.newQueuedRow(taskRef));
            }
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateEnqueueException(taskRef, e);
        }
    }
}
