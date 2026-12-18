/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmIncidentEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmIncidentRepository;

import com.palmyralabs.taskmesh.api.Incident;
import com.palmyralabs.taskmesh.api.IncidentStore;
import com.palmyralabs.taskmesh.api.TaskRef;
import lombok.RequiredArgsConstructor;

import java.time.Instant;
import java.util.List;

@RequiredArgsConstructor
public class JpaIncidentStore implements IncidentStore {

    private final TmIncidentRepository repository;

    @Override
    public void open(Incident incident) {
        TmIncidentEntity entity = new TmIncidentEntity();
        entity.setTaskType(incident.taskRef().taskType());
        entity.setTaskId(incident.taskRef().taskId());
        entity.setPartitionKey(incident.taskRef().partitionKey());
        entity.setReasonCode(incident.reasonCode());
        entity.setMessage(incident.message());
        entity.setCreatedAt(incident.createdAt());
        repository.save(entity);
    }

    @Override
    public void resolve(TaskRef taskRef, String resolvedBy) {
        List<TmIncidentEntity> open = repository.findByTaskTypeAndTaskIdAndPartitionKeyAndResolvedAtIsNull(
                taskRef.taskType(), taskRef.taskId(), taskRef.partitionKey());
        Instant now = Instant.now();
        for (TmIncidentEntity incident : open) {
            incident.setResolvedAt(now);
            incident.setResolvedBy(resolvedBy);
        }
        repository.saveAll(open);
    }
}
