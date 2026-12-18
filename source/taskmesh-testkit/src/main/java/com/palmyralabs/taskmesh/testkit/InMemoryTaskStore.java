/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.api.TaskRef;

import java.time.Instant;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryTaskStore {

    private enum Status {
        QUEUED, CLAIMED, YIELDED, COMPLETED, FAILED
    }

    private static class Row {
        TaskRef taskRef;
        Status status;
        String nodeId;
        int attemptCount;
        int retryCount;
        int maxRetries;
        Instant nextRetryAt;
    }

    static final int NO_EXECUTION_YET = -1;

    private final Map<TaskRef, Row> rows = new ConcurrentHashMap<>();
    private final int defaultMaxRetries;

    public InMemoryTaskStore() {
        this(3);
    }

    public InMemoryTaskStore(int defaultMaxRetries) {
        this.defaultMaxRetries = defaultMaxRetries;
    }

    public void enqueue(TaskRef taskRef) {
        rows.compute(taskRef, (ref, existing) -> {
            Row row = existing != null ? existing : new Row();
            row.taskRef = taskRef;
            row.status = Status.QUEUED;
            row.nodeId = null;
            row.nextRetryAt = null;
            if (existing == null) {
                row.attemptCount = 1;
                row.retryCount = NO_EXECUTION_YET;
                row.maxRetries = defaultMaxRetries;
            }
            return row;
        });
    }

    public void rerun(TaskRef taskRef) {
        rows.computeIfPresent(taskRef, (ref, row) -> {
            if (row.status == Status.QUEUED || row.status == Status.CLAIMED) {
                throw new IllegalStateException("Cannot rerun " + taskRef + " — status is " + row.status
                        + ", not yet terminal. rerun() only resurrects a task that has already "
                        + "COMPLETED/FAILED; a still-live task doesn't need it.");
            }
            row.status = Status.QUEUED;
            row.nodeId = null;
            row.nextRetryAt = null;
            row.attemptCount = row.attemptCount + 1;
            row.retryCount = NO_EXECUTION_YET;
            return row;
        });
    }

    public synchronized List<TaskRef> findClaimable(Instant now, int limit) {
        List<Row> visible = new ArrayList<>();
        for (Row row : rows.values()) {
            if (row.status != Status.QUEUED && row.status != Status.YIELDED) {
                continue;
            }
            if (row.nextRetryAt != null && row.nextRetryAt.isAfter(now)) {
                continue;
            }
            visible.add(row);
        }
        visible.sort(Comparator.comparing(row -> row.nextRetryAt, Comparator.nullsFirst(Comparator.naturalOrder())));
        List<TaskRef> candidates = new ArrayList<>();
        for (Row row : visible) {
            if (candidates.size() >= limit) {
                break;
            }
            candidates.add(row.taskRef);
        }
        return candidates;
    }

    synchronized AttemptCounters counters(TaskRef taskRef) {
        Row row = rows.get(taskRef);
        return row != null ? new AttemptCounters(row.attemptCount, row.retryCount) : AttemptCounters.NONE;
    }

    synchronized ClaimOutcome claim(TaskRef taskRef, String nodeId, RetryPolicy retryPolicy) {
        Row row = rows.get(taskRef);
        if (row == null || (row.status != Status.QUEUED && row.status != Status.YIELDED)) {
            return ClaimOutcome.LOST;
        }
        if (row.status != Status.YIELDED) {
            row.retryCount = row.retryCount + 1;
        }
        if (row.retryCount > Math.min(row.maxRetries, retryPolicy.maxRetries())) {
            row.retryCount = row.retryCount - 1;
            row.status = Status.FAILED;
            row.nodeId = null;
            return ClaimOutcome.EXHAUSTED;
        }
        row.status = Status.CLAIMED;
        row.nodeId = nodeId;
        return ClaimOutcome.WON;
    }

    synchronized RenewOutcome renew(TaskRef taskRef, String nodeId) {
        Row row = rows.get(taskRef);
        if (row == null || row.status != Status.CLAIMED || !nodeId.equals(row.nodeId)) {
            return RenewOutcome.LOST;
        }
        return RenewOutcome.RENEWED;
    }

    synchronized ReleaseOutcome release(TaskRef taskRef, String nodeId, ReleaseRequest request,
            RetryPolicy retryPolicy) {
        Row row = rows.get(taskRef);
        if (row == null || row.status != Status.CLAIMED || !nodeId.equals(row.nodeId)) {
            return ReleaseOutcome.LOST_OWNERSHIP;
        }
        return switch (request.disposition()) {
        case COMPLETED -> {
            row.status = Status.COMPLETED;
            row.nodeId = null;
            yield ReleaseOutcome.OK;
        }
        case FAILED_TERMINAL -> {
            row.status = Status.FAILED;
            row.nodeId = null;
            yield ReleaseOutcome.OK;
        }
        case RETRY -> {
            int nextRetry = row.retryCount + 1;
            if (nextRetry > Math.min(row.maxRetries, retryPolicy.maxRetries())) {
                row.status = Status.FAILED;
                row.nodeId = null;
                yield ReleaseOutcome.EXHAUSTED;
            }
            row.status = Status.QUEUED;
            row.nodeId = null;
            row.nextRetryAt = retryPolicy.nextRetryAt(nextRetry);
            yield ReleaseOutcome.OK;
        }
        case YIELD -> {
            row.status = Status.YIELDED;
            row.nodeId = null;
            row.nextRetryAt = request.notBefore();
            yield ReleaseOutcome.OK;
        }
        };
    }
}
