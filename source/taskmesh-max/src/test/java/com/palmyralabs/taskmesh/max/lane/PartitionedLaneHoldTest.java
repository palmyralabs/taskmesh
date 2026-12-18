/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

class PartitionedLaneHoldTest {

    private final Set<String> held = new HashSet<>();

    private final PartitionedPollerTest.FakeTable table = new PartitionedPollerTest.FakeTable() {
        @Override
        public boolean isHeld(TaskRef taskRef) {
            return held.contains(taskRef.partitionKey());
        }
    };

    private final PartitionedLane lane = new PartitionedLane(table, 64, 8, 100, 1000, 2, "node-1");

    private void queue(String partition, int n) {
        for (int i = 0; i < n; i++) {
            assertTrue(lane.offer(new TaskRef("T", partition + "-q" + i, partition), () -> {
            }));
        }
    }

    private int queued(String partition) {
        return lane.snapshot().stream().filter(p -> p.partitionKey().equals(partition))
                .mapToInt(PartitionSnapshot::queued).sum();
    }

    @Test
    void aHeldPartitionsQueuedTasksAreDroppedAndReported() {
        queue("58", 3);
        queue("59", 2);
        held.add("58");

        List<TaskRef> dropped = new ArrayList<>();
        lane.poll(Instant.now(), ref -> false, dropped::add);

        assertEquals(3, dropped.size());
        assertTrue(dropped.stream().allMatch(r -> r.partitionKey().equals("58")));
        assertEquals(0, queued("58"));
        assertEquals(2, queued("59"), "other partitions keep their queued work");
    }

    @Test
    void nothingIsDroppedWhileNothingIsHeld() {
        queue("58", 3);
        List<TaskRef> dropped = new ArrayList<>();
        lane.poll(Instant.now(), ref -> false, dropped::add);
        assertTrue(dropped.isEmpty());
        assertEquals(3, queued("58"));
    }
}
