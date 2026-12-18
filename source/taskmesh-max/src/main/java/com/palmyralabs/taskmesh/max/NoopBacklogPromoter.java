/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.PartitionedTaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.TaskRef;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

@RequiredArgsConstructor
public class NoopBacklogPromoter implements BacklogPromoter {

    private final TmTaskRepository taskRepository;
    private final TmInFlightRepository inFlightRepository;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void onEnqueue(TaskRef taskRef, String nodeId) {
        transactionTemplate.executeWithoutResult(status -> {
            TaskId id = new TaskId(taskRef.taskType(), taskRef.taskId());
            if (inFlightRepository.findById(id).isPresent()) {
                return;
            }
            Instant now = Instant.now();
            PartitionedTaskId taskId = new PartitionedTaskId(taskRef.taskType(), taskRef.taskId(),
                    taskRef.partitionKey());
            int attemptCount = taskRepository.findById(taskId).map(TmTaskEntity::getAttemptCount).orElse(0) + 1;
            inFlightRepository.save(
                    TmTaskEntities.newReservedRow(taskRef, nodeId, attemptCount, TmTaskEntities.NO_EXECUTION_YET));
            taskRepository.findById(taskId).ifPresent(task -> {
                task.setPromotedAt(now);
                taskRepository.save(task);
            });
        });
    }

    @Override
    public int promote(String taskType, Instant now, int limit) {
        return 0;
    }
}
