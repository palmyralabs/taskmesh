/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple.repository;

import com.palmyralabs.taskmesh.simple.entity.TaskId;
import com.palmyralabs.taskmesh.simple.entity.TaskStatus;
import com.palmyralabs.taskmesh.simple.entity.TmInFlightEntity;

import com.palmyralabs.taskmesh.api.TaskRef;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface TmInFlightRepository extends JpaRepository<TmInFlightEntity, TaskId> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET " + "f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED, "
            + "f.nodeId = :nodeId, "
            + "f.retryCount = f.retryCount + CASE WHEN f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED "
            + "                                  THEN 0 ELSE 1 END, "
            + "f.claimedAt = CASE WHEN f.nodeId <> :nodeId OR f.claimedAt IS NULL OR f.claimedAt < :reclaimCutoff "
            + "                   THEN :now ELSE f.claimedAt END, "
            + "f.leaseExpiresAt = :leaseExpiresAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND (" + "     f.status IS NULL "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED    AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED    AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED   AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED  AND f.nodeId = :nodeId AND f.updatedAt >= :affinityCutoff) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED  AND (f.updatedAt IS NULL OR f.updatedAt < :affinityCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED   AND f.updatedAt < :claimTimeoutCutoff)"
            + ")")
    int claimMultiNode(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("nodeId") String nodeId, @Param("now") Instant now, @Param("reclaimCutoff") Instant reclaimCutoff,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, @Param("leaseExpiresAt") Instant leaseExpiresAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.leaseExpiresAt = :leaseExpiresAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED AND f.leaseExpiresAt >= :now")
    int renewMultiNode(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("nodeId") String nodeId, @Param("now") Instant now, @Param("leaseExpiresAt") Instant leaseExpiresAt);

    @Query("SELECT new com.palmyralabs.taskmesh.api.TaskRef(f.taskType, f.taskId) FROM TmInFlightEntity f "
            + "WHERE f.nextRetryAt <= :now AND (" + "     f.status IS NULL "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED    AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED    AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED   AND (f.nodeId IS NULL OR f.updatedAt < :reservationCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED   AND f.nodeId = :nodeId) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED  AND f.nodeId = :nodeId AND f.updatedAt >= :affinityCutoff) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED  AND (f.updatedAt IS NULL OR f.updatedAt < :affinityCutoff)) "
            + "  OR (f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED   AND f.updatedAt < :claimTimeoutCutoff)"
            + ") ORDER BY f.nextRetryAt ASC")
    List<TaskRef> findClaimableMultiNode(@Param("nodeId") String nodeId, @Param("now") Instant now,
            @Param("reservationCutoff") Instant reservationCutoff, @Param("affinityCutoff") Instant affinityCutoff,
            @Param("claimTimeoutCutoff") Instant claimTimeoutCutoff, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED")
    int markReleased(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED, "
            + "f.leaseExpiresAt = null, f.nextRetryAt = :nextRetryAt, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED")
    int markYielded(@Param("taskType") String taskType, @Param("taskId") String taskId, @Param("nodeId") String nodeId,
            @Param("now") Instant now, @Param("nextRetryAt") Instant nextRetryAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED, "
            + "f.nodeId = :nodeId, f.claimedAt = :now, f.updatedAt = :now, "
            + "f.retryCount = f.retryCount + CASE WHEN f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED "
            + "                                  THEN 0 ELSE 1 END "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId "
            + "AND (f.status IS NULL OR f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED "
            + "     OR f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED)")
    int claimSingleNode(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("nodeId") String nodeId, @Param("now") Instant now);

    @Query("SELECT new com.palmyralabs.taskmesh.api.TaskRef(f.taskType, f.taskId) FROM TmInFlightEntity f "
            + "WHERE (f.status IS NULL OR f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.QUEUED "
            + "     OR f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.YIELDED) "
            + "AND f.nextRetryAt <= :now ORDER BY f.nextRetryAt ASC")
    List<TaskRef> findClaimableSingleNode(@Param("now") Instant now, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = null, f.nodeId = null, f.claimedAt = null, f.updatedAt = :now "
            + "WHERE f.taskType = :taskType AND f.taskId = :taskId AND f.nodeId = :nodeId "
            + "AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED")
    int resetUnclaimed(@Param("taskType") String taskType, @Param("taskId") String taskId,
            @Param("nodeId") String nodeId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TmInFlightEntity f SET f.status = null, f.nodeId = null, f.claimedAt = null, f.updatedAt = :now "
            + "WHERE f.nodeId = :nodeId AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED")
    int recoverOwnClaims(@Param("nodeId") String nodeId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TmInFlightEntity f WHERE f.taskType = :taskType AND f.taskId = :taskId "
            + "AND f.nodeId = :nodeId AND f.status = com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED")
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
            + "AND f.status IN (com.palmyralabs.taskmesh.simple.entity.TaskStatus.CLAIMED, "
            + "com.palmyralabs.taskmesh.simple.entity.TaskStatus.RELEASED) GROUP BY f.status")
    List<Object[]> countByTaskType(@Param("taskType") String taskType);
}
