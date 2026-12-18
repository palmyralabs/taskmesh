/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.entity.TmInFlightEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;

import com.palmyralabs.taskmesh.api.TaskRef;

import java.time.Instant;

final class TmTaskEntities {

    private TmTaskEntities() {
    }

    static final int UNBOUNDED_MAX_RETRIES = Integer.MAX_VALUE;

    static final int NO_EXECUTION_YET = -1;

    static TmTaskEntity newQueuedRow(TaskRef taskRef) {
        TmTaskEntity entity = new TmTaskEntity();
        entity.setTaskType(taskRef.taskType());
        entity.setTaskId(taskRef.taskId());
        entity.setPartitionKey(taskRef.partitionKey());
        entity.setStatus(TaskStatus.QUEUED);
        entity.setAttemptCount(0);
        entity.setRetryCount(0);
        entity.setMaxRetries(UNBOUNDED_MAX_RETRIES);
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return entity;
    }

    static TmInFlightEntity newReservedRow(TaskRef taskRef, String nodeId, int attemptCount, int retryCount) {
        TmInFlightEntity entity = new TmInFlightEntity();
        entity.setTaskType(taskRef.taskType());
        entity.setTaskId(taskRef.taskId());
        entity.setPartitionKey(taskRef.partitionKey());
        entity.setStatus(TaskStatus.QUEUED);
        entity.setNodeId(nodeId);
        entity.setAttemptCount(attemptCount);
        entity.setRetryCount(retryCount);
        entity.setMaxRetries(UNBOUNDED_MAX_RETRIES);
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setNextRetryAt(now);
        return entity;
    }
}
