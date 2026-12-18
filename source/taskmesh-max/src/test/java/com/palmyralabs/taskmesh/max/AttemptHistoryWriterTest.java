/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryId;
import com.palmyralabs.taskmesh.max.jpa.repository.TmAttemptHistoryRepository;

import com.palmyralabs.taskmesh.api.HistoryEvent;
import com.palmyralabs.taskmesh.api.HistoryEventType;
import com.palmyralabs.taskmesh.api.TaskRef;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@DataJpaTest
class AttemptHistoryWriterTest {

    @Autowired
    private TmAttemptHistoryRepository repository;

    @Test
    void oneRowPerAttemptUpdatedInPlaceThroughToCompletion() {
        AttemptHistoryWriter writer = new AttemptHistoryWriter(repository);
        TaskRef ref = new TaskRef("T", "attempt-1", "P1");

        writer.record(new HistoryEvent(ref, 1, 0, HistoryEventType.STARTED, null, Instant.now(), "node-1"));
        TmAttemptHistoryId id = new TmAttemptHistoryId("T", "attempt-1", 1, 0, "P1");
        TmAttemptHistoryEntity afterStart = repository.findById(id).orElseThrow();
        assertEquals(HistoryEventType.STARTED, afterStart.getStatus());
        assertNotNull(afterStart.getStartedAt());
        assertNull(afterStart.getEndedAt());

        writer.record(new HistoryEvent(ref, 1, 0, HistoryEventType.HEARTBEAT, "still going", Instant.now(), "node-1"));
        TmAttemptHistoryEntity afterHeartbeat = repository.findById(id).orElseThrow();
        assertEquals(HistoryEventType.HEARTBEAT, afterHeartbeat.getStatus(),
                "non-terminal events still update the same row");
        assertNull(afterHeartbeat.getEndedAt(), "non-terminal events must not close the row");

        writer.record(new HistoryEvent(ref, 1, 0, HistoryEventType.COMPLETED, null, Instant.now(), "node-1"));
        TmAttemptHistoryEntity afterComplete = repository.findById(id).orElseThrow();
        assertEquals(HistoryEventType.COMPLETED, afterComplete.getStatus());
        assertNotNull(afterComplete.getEndedAt());

        assertEquals(1, repository.count(), "must stay exactly one row for this attempt, never a second insert");
    }

    @Test
    void terminalEventWithNoPriorStartedStillCreatesARow() {
        AttemptHistoryWriter writer = new AttemptHistoryWriter(repository);
        TaskRef ref = new TaskRef("T", "no-processor", "P1");

        writer.record(new HistoryEvent(ref, 1, 0, HistoryEventType.FAILED, "NO_PROCESSOR", Instant.now(), "node-1"));

        TmAttemptHistoryEntity row = repository.findById(new TmAttemptHistoryId("T", "no-processor", 1, 0, "P1"))
                .orElseThrow();
        assertEquals(HistoryEventType.FAILED, row.getStatus());
        assertNotNull(row.getEndedAt());
    }
}
