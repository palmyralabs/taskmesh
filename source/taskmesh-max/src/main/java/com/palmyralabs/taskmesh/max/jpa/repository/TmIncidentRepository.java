/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.TmIncidentEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmIncidentId;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TmIncidentRepository extends JpaRepository<TmIncidentEntity, TmIncidentId> {

    List<TmIncidentEntity> findByTaskTypeAndTaskIdAndPartitionKeyAndResolvedAtIsNull(String taskType, String taskId,
            String partitionKey);

    Optional<TmIncidentEntity> findFirstByTaskTypeAndTaskIdAndPartitionKeyAndResolvedAtIsNull(String taskType,
            String taskId, String partitionKey);
}
