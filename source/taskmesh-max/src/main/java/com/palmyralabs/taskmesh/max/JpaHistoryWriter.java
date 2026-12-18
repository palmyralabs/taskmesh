/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmHistoryEventEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmHistoryEventRepository;

import com.palmyralabs.taskmesh.api.HistoryEvent;
import com.palmyralabs.taskmesh.api.HistoryWriter;

public class JpaHistoryWriter implements HistoryWriter {

    private final TmHistoryEventRepository repository;
    private final HistoryLevel level;

    public JpaHistoryWriter(TmHistoryEventRepository repository) {
        this(repository, HistoryLevel.VERBOSE);
    }

    public JpaHistoryWriter(TmHistoryEventRepository repository, HistoryLevel level) {
        this.repository = repository;
        this.level = level;
    }

    @Override
    public void record(HistoryEvent event) {
        if (!level.records(event.type())) {
            return;
        }
        TmHistoryEventEntity entity = new TmHistoryEventEntity();
        entity.setTaskType(event.taskRef().taskType());
        entity.setTaskId(event.taskRef().taskId());
        entity.setPartitionKey(event.taskRef().partitionKey());
        entity.setAttemptCount(event.attemptCount());
        entity.setRetryCount(event.retryCount());
        entity.setEventType(event.type());
        entity.setDetail(event.detail());
        entity.setOccurredAt(event.occurredAt());
        repository.save(entity);
    }
}
