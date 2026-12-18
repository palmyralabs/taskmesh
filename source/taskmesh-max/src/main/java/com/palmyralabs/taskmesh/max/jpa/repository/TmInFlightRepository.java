/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.TaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.entity.TmInFlightEntity;

import com.palmyralabs.taskmesh.api.TaskRef;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface TmInFlightRepository extends JpaRepository<TmInFlightEntity, TaskId>, TmInFlightOrderedInsert {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET " + "f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED, "
            + "f.nodeId = :nodeId, "
            + "f.retryCount = f.retryCount + CASE WHEN f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED "
            + "                                  THEN 0 ELSE 1 END, "
            + "f.claimedAt = CASE WHEN f.nodeId <> :nodeId OR f.claimedAt IS NULL OR f.claimedAt < :reclaimCutoff "
            + "                   THEN :now ELSE f.claimedAt END, "
            + "f.leaseExpiresAt = :leaseExpiresAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND (" + "     f.status IS NULL "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND f.nodeId = :nodeId AND f.updatedAt >= :affinityCutoff) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND (f.updatedAt IS NULL OR f.updatedAt < :affinityCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.updatedAt < :claimTimeoutCutoff)"
            + ")")
    int claim(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now, @Param("reclaimCutoff") Instant reclaimCutoff,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("leaseExpiresAt") Instant leaseExpiresAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.leaseExpiresAt = :leaseExpiresAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED AND f.leaseExpiresAt >= :now")
    int renew(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now, @Param("leaseExpiresAt") Instant leaseExpiresAt);

    String CLAIMABLE_WHERE = "WHERE f.nextRetryAt <= :now AND (" + "     f.status IS NULL "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND f.nodeId = :nodeId AND f.updatedAt >= :affinityCutoff) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND (f.updatedAt IS NULL OR f.updatedAt < :affinityCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.updatedAt < :claimTimeoutCutoff)"
            + ")";

    String NOT_HELD = " AND CONCAT(f.taskType, '|', f.partitionKey) NOT IN :held";

    java.util.Set<String> NOTHING_HELD = java.util.Set.of("|");

    @Query("SELECT new com.palmyralabs.taskmesh.api.TaskRef(f.taskType, f.taskId, f.partitionKey) FROM TmInFlightEntity f "
            + CLAIMABLE_WHERE + NOT_HELD + " ORDER BY f.nextRetryAt ASC, f.createdAt ASC")
    List<TaskRef> findClaimable(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("held") java.util.Collection<String> held,
            Pageable pageable);

    @Query("SELECT new com.palmyralabs.taskmesh.api.TaskRef(f.taskType, f.taskId, f.partitionKey) FROM TmInFlightEntity f "
            + CLAIMABLE_WHERE + NOT_HELD + " AND f.partitionKey = :partitionKey"
            + " ORDER BY f.nextRetryAt ASC, f.createdAt ASC")
    List<TaskRef> findClaimableInPartition(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("partitionKey") String partitionKey,
            @Param("held") java.util.Collection<String> held, Pageable pageable);

    @Query("SELECT new com.palmyralabs.taskmesh.api.TaskRef(f.taskType, f.taskId, f.partitionKey) FROM TmInFlightEntity f "
            + CLAIMABLE_WHERE + NOT_HELD + " AND f.partitionKey NOT IN :excluded"
            + " ORDER BY f.nextRetryAt ASC, f.createdAt ASC")
    List<TaskRef> findClaimableNotInPartitions(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff,
            @Param("excluded") java.util.Collection<String> excluded, @Param("held") java.util.Collection<String> held,
            Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED")
    int markReleased(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED, "
            + "f.leaseExpiresAt = null, f.nextRetryAt = :nextRetryAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED")
    int markYielded(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now, @Param("nextRetryAt") Instant nextRetryAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TmInFlightEntity f WHERE f.taskType = :taskType AND f.taskId = :taskId "
            + "AND f.nodeId = :nodeId AND f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED")
    int deleteOwned(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TmInFlightEntity f WHERE f.taskType = :taskType AND f.taskId = :taskId")
    void deleteByTaskTypeAndTaskId(@Param("taskType") String taskType, @Param("taskId") String taskId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = null, f.nodeId = null, f.claimedAt = null, "
            + "f.leaseExpiresAt = null, f.attemptCount = f.attemptCount + 1, f.retryCount = -1, "
            + "f.nextRetryAt = :now, f.updatedAt = :now " + "WHERE f.taskType = :taskType AND f.taskId = :taskId")
    int resetForRerun(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("now") Instant now);

    List<TmInFlightEntity> findByTaskTypeAndStatus(String taskType, TaskStatus status);

    @Query("SELECT f.status, COUNT(f) FROM TmInFlightEntity f WHERE f.taskType = :taskType "
            + "AND f.status IN (com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED, "
            + "com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED) GROUP BY f.status")
    List<Object[]> countByTaskType(@Param("taskType") String taskType);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "INSERT INTO tm_in_flight (task_type, task_id, partition_key, status, node_id, "
            + "attempt_count, retry_count, max_retries, next_retry_at, created_at, updated_at) "
            + "SELECT t.task_type, t.task_id, t.partition_key, 'QUEUED', :nodeId, "
            + "t.attempt_count + 1, -1, :maxRetries, :now, :now, :now " + "FROM tm_task t "
            + "WHERE t.task_type = :taskType AND t.partition_key IN :partitionKeys "
            + "AND t.task_id IN :taskIds AND t.promoted_at = :now " + "AND NOT EXISTS (SELECT 1 FROM tm_in_flight f "
            + "                WHERE f.task_type = t.task_type AND f.task_id = t.task_id)", nativeQuery = true)
    int insertPromotedSlice(@Param("taskType") String taskType,
            @Param("partitionKeys") Collection<String> partitionKeys, @Param("taskIds") List<String> taskIds,
            @Param("now") Instant now, @Param("nodeId") String nodeId, @Param("maxRetries") int maxRetries);

    @Query("SELECT COUNT(f) FROM TmInFlightEntity f " + "WHERE f.nextRetryAt <= :now AND (" + "     f.status IS NULL "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.QUEUED    AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.YIELDED   AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND f.nodeId = :nodeId AND f.updatedAt >= :affinityCutoff) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.RELEASED  AND (f.updatedAt IS NULL OR f.updatedAt < :affinityCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED   AND f.updatedAt < :claimTimeoutCutoff)"
            + ")" + NOT_HELD)
    long countClaimable(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("held") java.util.Collection<String> held);

    @Query("SELECT f.taskType, f.partitionKey, COUNT(f) FROM TmInFlightEntity f " + CLAIMABLE_WHERE + NOT_HELD
            + " GROUP BY f.taskType, f.partitionKey")
    List<Object[]> countClaimableByPartition(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("held") java.util.Collection<String> held);

}
