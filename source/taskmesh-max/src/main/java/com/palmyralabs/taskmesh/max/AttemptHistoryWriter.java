package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryId;
import com.palmyralabs.taskmesh.max.jpa.repository.TmAttemptHistoryRepository;

import com.palmyralabs.taskmesh.api.HistoryEvent;
import com.palmyralabs.taskmesh.api.HistoryEventType;
import com.palmyralabs.taskmesh.api.HistoryWriter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class AttemptHistoryWriter implements HistoryWriter {

    private final TmAttemptHistoryRepository repository;

    @Override
    public void record(HistoryEvent event) {
        TmAttemptHistoryId id = new TmAttemptHistoryId(event.taskRef().taskType(), event.taskRef().taskId(),
                event.attemptCount(), event.retryCount(), event.taskRef().partitionKey());

        if (event.type() == HistoryEventType.STARTED) {
            TmAttemptHistoryEntity entity = new TmAttemptHistoryEntity();
            entity.setTaskType(id.getTaskType());
            entity.setTaskId(id.getTaskId());
            entity.setAttemptCount(id.getAttemptCount());
            entity.setRetryCount(id.getRetryCount());
            entity.setPartitionKey(id.getPartitionKey());
            entity.setStatus(HistoryEventType.STARTED);
            entity.setStartedAt(event.occurredAt());
            entity.setNodeId(event.nodeId());
            repository.save(entity);
            return;
        }

        repository.findById(id).ifPresentOrElse(entity -> {
            entity.setStatus(event.type());
            entity.setDetail(event.detail());
            entity.setNodeId(event.nodeId());
            if (isTerminal(event.type())) {
                entity.setEndedAt(event.occurredAt());
            }
            repository.save(entity);
        }, () -> {
            TmAttemptHistoryEntity entity = new TmAttemptHistoryEntity();
            entity.setTaskType(id.getTaskType());
            entity.setTaskId(id.getTaskId());
            entity.setAttemptCount(id.getAttemptCount());
            entity.setRetryCount(id.getRetryCount());
            entity.setPartitionKey(id.getPartitionKey());
            entity.setStatus(event.type());
            entity.setStartedAt(event.occurredAt());
            entity.setDetail(event.detail());
            entity.setNodeId(event.nodeId());
            if (isTerminal(event.type())) {
                entity.setEndedAt(event.occurredAt());
            }
            repository.save(entity);
        });
    }

    private static boolean isTerminal(HistoryEventType type) {
        return type == HistoryEventType.COMPLETED || type == HistoryEventType.FAILED;
    }
}
