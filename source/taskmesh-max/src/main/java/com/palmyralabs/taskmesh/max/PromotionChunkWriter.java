/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

final class PromotionChunkWriter {

    private final TmTaskRepository taskRepository;
    private final TmInFlightRepository inFlightRepository;
    private final String nodeId;
    private final InFlightWindow window;

    PromotionChunkWriter(TmTaskRepository taskRepository, TmInFlightRepository inFlightRepository, String nodeId,
            InFlightWindow window) {
        this.taskRepository = taskRepository;
        this.inFlightRepository = inFlightRepository;
        this.nodeId = nodeId;
        this.window = window;
    }

    int write(String taskType, List<TmTaskEntity> rows, Instant marker) {
        List<String> ids = rows.stream().map(TmTaskEntity::getTaskId).toList();
        Set<String> partitions = rows.stream().map(TmTaskEntity::getPartitionKey).collect(Collectors.toSet());
        if (taskRepository.stampPromoted(taskType, partitions, ids, marker) == 0) {
            return 0;
        }
        int inserted = inFlightRepository.insertPromotedInOrder(taskType, List.copyOf(partitions), ids, marker, nodeId,
                TmTaskEntities.UNBOUNDED_MAX_RETRIES);
        if (window != null) {
            window.promoted(inserted);
        }
        return inserted;
    }
}
