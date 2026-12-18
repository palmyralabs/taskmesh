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
import java.time.temporal.ChronoUnit;
import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

class TmInFlightOrderedInsertImpl implements TmInFlightOrderedInsert {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public int insertPromotedInOrder(String taskType, List<String> partitionKeys, List<String> taskIds, Instant marker,
            String nodeId, int maxRetries) {
        if (taskIds.isEmpty()) {
            return 0;
        }
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < taskIds.size(); i++) {
            values.append(i == 0 ? "" : ", ").append("(?").append(2 * i + 6).append(", CAST(?").append(2 * i + 7)
                    .append(" AS TIMESTAMP WITH TIME ZONE))");
        }
        StringBuilder keys = new StringBuilder();
        int keyParam = 2 * taskIds.size() + 6;
        for (int i = 0; i < partitionKeys.size(); i++) {
            keys.append(i == 0 ? "" : ", ").append('?').append(keyParam + i);
        }
        String sql = "INSERT INTO tm_in_flight (task_type, task_id, partition_key, status, node_id, "
                + "attempt_count, retry_count, max_retries, next_retry_at, created_at, updated_at) "
                + "SELECT t.task_type, t.task_id, t.partition_key, 'QUEUED', ?1, "
                + "t.attempt_count + 1, -1, ?2, ?3, v.pos_at, ?3 " + "FROM tm_task t JOIN (VALUES " + values
                + ") v(task_id, pos_at) ON v.task_id = t.task_id " + "WHERE t.task_type = ?4 AND t.partition_key IN ("
                + keys + ") AND t.promoted_at = ?5 " + "AND NOT EXISTS (SELECT 1 FROM tm_in_flight f "
                + "                WHERE f.task_type = t.task_type AND f.task_id = t.task_id)";
        entityManager.flush();
        Query q = entityManager.createNativeQuery(sql);
        q.setParameter(1, nodeId);
        q.setParameter(2, maxRetries);
        q.setParameter(3, marker);
        q.setParameter(4, taskType);
        q.setParameter(5, marker);
        for (int i = 0; i < taskIds.size(); i++) {
            q.setParameter(2 * i + 6, taskIds.get(i));
            q.setParameter(2 * i + 7, marker.plus(i, ChronoUnit.MICROS));
        }
        for (int i = 0; i < partitionKeys.size(); i++) {
            q.setParameter(keyParam + i, partitionKeys.get(i));
        }
        int inserted = q.executeUpdate();
        entityManager.clear();
        return inserted;
    }
}
