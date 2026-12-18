/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.TmHistoryEventEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmHistoryEventId;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TmHistoryEventRepository extends JpaRepository<TmHistoryEventEntity, TmHistoryEventId> {

    List<TmHistoryEventEntity> findByTaskTypeAndTaskIdAndPartitionKeyOrderByIdAsc(String taskType, String taskId,
            String partitionKey);
}
