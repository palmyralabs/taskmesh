/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple.repository;

import com.palmyralabs.taskmesh.simple.entity.TmIncidentEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TmIncidentRepository extends JpaRepository<TmIncidentEntity, Long> {

    List<TmIncidentEntity> findByTaskTypeAndTaskIdAndResolvedAtIsNull(String taskType, String taskId);

    Optional<TmIncidentEntity> findFirstByTaskTypeAndTaskIdAndResolvedAtIsNull(String taskType, String taskId);
}
