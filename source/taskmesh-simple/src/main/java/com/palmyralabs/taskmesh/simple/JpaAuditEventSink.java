/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.simple.entity.TmAuditEventEntity;
import com.palmyralabs.taskmesh.simple.repository.TmAuditEventRepository;

import com.palmyralabs.taskmesh.api.AuditEvent;
import com.palmyralabs.taskmesh.api.AuditEventSink;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class JpaAuditEventSink implements AuditEventSink {

    private final TmAuditEventRepository repository;

    @Override
    public void record(AuditEvent event) {
        TmAuditEventEntity entity = new TmAuditEventEntity();
        entity.setEventType(event.eventType());
        if (event.taskRef() != null) {
            entity.setTaskType(event.taskRef().taskType());
            entity.setTaskId(event.taskRef().taskId());
        }
        entity.setActorType(event.actorType());
        entity.setPerformedBy(event.performedBy());
        entity.setMessage(event.message());
        entity.setOccurredAt(event.occurredAt());
        repository.save(entity);
    }
}
