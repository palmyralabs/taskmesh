/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.PartitionedTaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TmTaskRepository extends JpaRepository<TmTaskEntity, PartitionedTaskId> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmTaskEntity t SET t.status = :status, "
            + "t.attemptCount = :attemptCount, t.retryCount = :retryCount, t.maxRetries = :maxRetries, "
            + "t.reasonCode = :reasonCode, t.errorSummary = :errorSummary, t.updatedAt = :now "
            + "WHERE t.taskType = :taskType AND t.taskId = :taskId AND t.partitionKey = :partitionKey")
    int terminalUpdate(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("partitionKey") String partitionKey, @Param("status") TaskStatus status,
            @Param("attemptCount") int attemptCount, @Param("retryCount") int retryCount,
            @Param("maxRetries") int maxRetries, @Param("reasonCode") String reasonCode,
            @Param("errorSummary") String errorSummary, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TmTaskEntity t WHERE t.taskType = :taskType AND t.taskId = :taskId AND t.partitionKey = :partitionKey")
    Optional<TmTaskEntity> lockByPk(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("partitionKey") String partitionKey);

    List<TmTaskEntity> findByTaskTypeAndStatus(String taskType, TaskStatus status);

    @Query("SELECT t.status, COUNT(t) FROM TmTaskEntity t WHERE t.taskType = :taskType GROUP BY t.status")
    List<Object[]> countByTaskType(@Param("taskType") String taskType);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmTaskEntity t SET t.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED, "
            + "t.promotedAt = :now, "
            + "t.updatedAt = :now WHERE t.taskType = :taskType AND t.taskId = :taskId AND t.partitionKey = :partitionKey")
    int forceRequeue(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("partitionKey") String partitionKey, @Param("now") Instant now);

    @Query("SELECT t FROM TmTaskEntity t WHERE t.taskType = :taskType AND t.status = "
            + "com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED AND t.promotedAt IS NULL "
            + "ORDER BY t.createdAt ASC")
    List<TmTaskEntity> findUnpromoted(@Param("taskType") String taskType, Pageable pageable);

    @Query("SELECT t FROM TmTaskEntity t WHERE t.taskType = :taskType AND t.status = "
            + "com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED AND t.promotedAt IS NULL "
            + "AND t.partitionKey NOT IN :excluded ORDER BY t.createdAt ASC")
    List<TmTaskEntity> findUnpromotedExcluding(@Param("taskType") String taskType,
            @Param("excluded") java.util.Collection<String> excluded, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmTaskEntity t SET t.promotedAt = :now "
            + "WHERE t.taskType = :taskType AND t.partitionKey IN :partitionKeys "
            + "AND t.taskId IN :taskIds AND t.promotedAt IS NULL")
    int stampPromoted(@Param("taskType") String taskType, @Param("partitionKeys") Collection<String> partitionKeys,
            @Param("taskIds") List<String> taskIds, @Param("now") Instant now);
}
