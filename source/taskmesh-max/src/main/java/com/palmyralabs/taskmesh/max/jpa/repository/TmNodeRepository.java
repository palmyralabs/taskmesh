/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.jpa.repository;

import java.time.Instant;

import com.palmyralabs.taskmesh.max.jpa.entity.TmNodeEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TmNodeRepository extends JpaRepository<TmNodeEntity, String> {

    @Transactional(readOnly = true)
    @Query("select count(n) from TmNodeEntity n where n.lastHeartbeatAt > :since and n.paused = false")
    long countLive(@Param("since") Instant since);
}
