/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.PartitionedTaskId;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskId;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.TaskRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
class JpaBacklogPromoterTest {

    private static final String P = "P1";

    @Autowired
    private TmTaskRepository taskRepository;

    @Autowired
    private TmInFlightRepository inFlightRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;
    private PartitionedTaskLedger ledger;
    private JpaBacklogPromoter promoter;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        ledger = new PartitionedTaskLedger(taskRepository, inFlightRepository, transactionTemplate, () -> "node-1",
                new ExponentialBackoffRetryPolicy(3, java.time.Duration.ofMillis(1), java.time.Duration.ofMillis(1)),
                java.time.Duration.ofMinutes(5), java.time.Duration.ofSeconds(30), java.time.Duration.ofSeconds(60),
                java.time.Duration.ofMinutes(10), java.time.Duration.ofSeconds(60));
        promoter = windowed(500, 1000);
    }

    private JpaBacklogPromoter windowed(int low, int high) {
        return windowed(ledger, low, high);
    }

    private JpaBacklogPromoter windowed(PartitionedTaskLedger against, int low, int high) {
        return new JpaBacklogPromoter(taskRepository, inFlightRepository, transactionTemplate, against, "node-1", low,
                high);
    }

    private void enqueueAll(String taskType, int count) {
        for (int i = 0; i < count; i++) {
            ledger.enqueue(new TaskRef(taskType, taskType + "-" + i, P));
        }
    }

    private long hotRows() {
        return inFlightRepository.count();
    }

    private long claimable() {
        return ledger.countClaimable(Instant.now());
    }

    @Test
    void onEnqueueIsANoOpAndLeavesNoHotRow() {
        TaskRef taskRef = new TaskRef("T", "1", P);
        ledger.enqueue(taskRef);
        promoter.onEnqueue(taskRef, "node-1");

        assertTrue(inFlightRepository.findById(new TaskId("T", "1")).isEmpty(),
                "throttled promoter must never create the hot row from onEnqueue");
    }

    @Test
    void promoteRespectsLimitAndOnlyPicksUpUnpromotedRows() {
        for (int i = 0; i < 5; i++) {
            ledger.enqueue(new TaskRef("T", String.valueOf(i), P));
        }

        int promoted = promoter.promote("T", Instant.now(), 3);

        assertEquals(3, promoted);
        long hotCount = 0;
        for (int i = 0; i < 5; i++) {
            if (inFlightRepository.findById(new TaskId("T", String.valueOf(i))).isPresent()) {
                hotCount++;
            }
        }
        assertEquals(3, hotCount, "only the batch limit's worth of hot rows should exist yet");
    }

    @Test
    void promoteStampsPromotedAtSoARepeatCallDoesNotRePromote() {
        TaskRef taskRef = new TaskRef("T", "1", P);
        ledger.enqueue(taskRef);

        assertEquals(1, promoter.promote("T", Instant.now(), 10));
        assertEquals(0, promoter.promote("T", Instant.now(), 10), "already-promoted row must not be picked up again");

        assertTrue(taskRepository.findById(new PartitionedTaskId("T", "1", P)).orElseThrow().getPromotedAt() != null);
    }

    @Test
    void promoteReturnsZeroWhenBacklogIsEmpty() {
        assertEquals(0, promoter.promote("T", Instant.now(), 10));
    }

    @Test
    void promoteCarriesPartitionKeyOntoTheCreatedHotRow() {
        TaskRef taskRef = new TaskRef("T", "1", P);
        ledger.enqueue(taskRef);

        promoter.promote("T", Instant.now(), 10);

        assertEquals(P, inFlightRepository.findById(new TaskId("T", "1")).orElseThrow().getPartitionKey(),
                "promoted hot row must carry the same partitionKey as its source tm_task row");
    }

    @Test
    void promoteMustNotUpsertOverAnExistingHotRow() {
        TaskRef taskRef = new TaskRef("T", "guard-1", P);
        ledger.enqueue(taskRef);
        assertEquals(com.palmyralabs.taskmesh.api.ClaimOutcome.WON, transactionTemplate.execute(st -> {
            promoter.promote("T", Instant.now(), 10);
            return ledger.claim(taskRef);
        }));

        transactionTemplate.executeWithoutResult(
                st -> taskRepository.findById(new PartitionedTaskId("T", "guard-1", P)).ifPresent(task -> {
                    task.setPromotedAt(null);
                    taskRepository.save(task);
                }));

        promoter.promote("T", Instant.now(), 10);

        var hot = inFlightRepository.findById(new TaskId("T", "guard-1")).orElseThrow();
        assertEquals(com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus.CLAIMED, hot.getStatus(),
                "promotion must leave a claimed task alone, not reset it to unclaimed");
        assertEquals("node-1", hot.getNodeId(), "and must not take the claim away from its owner");
    }

    @Test
    void rerunStampsPromotedAtSoTheBacklogScanSkipsTheTaskItJustRevived() {
        TaskRef taskRef = new TaskRef("T", "rerun-1", P);
        ledger.enqueue(taskRef);

        transactionTemplate.executeWithoutResult(st -> ledger.rerun(taskRef));

        var cold = taskRepository.findById(new PartitionedTaskId("T", "rerun-1", P)).orElseThrow();
        assertTrue(cold.getPromotedAt() != null,
                "rerun created the hot row, so the cold row is promoted and must say so");
        assertTrue(inFlightRepository.findById(new TaskId("T", "rerun-1")).isPresent(), "and the hot row exists");

        assertEquals(0, promoter.promote("T", Instant.now(), 10), "so the backlog scan must not pick it up at all");
    }

    @Test
    void promoteStopsAtTheHighWatermarkNoMatterHowDeepTheBacklogIs() {
        enqueueAll("W1", 40);

        int promoted = windowed(3, 5).promote("W1", Instant.now(), 1000);

        assertEquals(5, promoted, "promotion fills the window, not the backlog");
        assertEquals(5, hotRows(), "and tm_in_flight is held at the high watermark");
    }

    @Test
    void promoteDoesNothingWhileTheLevelIsStillAboveTheLowWatermark() {
        enqueueAll("W2", 40);
        JpaBacklogPromoter promoter = windowed(3, 5);
        assertEquals(5, promoter.promote("W2", Instant.now(), 1000));

        assertEquals(0, promoter.promote("W2", Instant.now(), 1000),
                "level is 5, still at/above the low watermark of 3 — nothing to do");
        assertEquals(0, promoter.promote("W2", Instant.now(), 1000), "and it stays that way across cycles");
        assertEquals(5, hotRows());
    }

    @Test
    void promoteTopsBackUpOnceTheLevelFallsBelowTheLowWatermark() {
        enqueueAll("W3", 40);
        JpaBacklogPromoter promoter = windowed(3, 5);
        promoter.promote("W3", Instant.now(), 1000);
        assertEquals(5, hotRows());

        List<String> promoted = promotedIds("W3");
        transactionTemplate.executeWithoutResult(status -> {
            for (int i = 0; i < 3; i++) {
                inFlightRepository.deleteByTaskTypeAndTaskId("W3", promoted.get(i));
            }
        });
        assertEquals(2, hotRows(), "precondition: the level dipped below the low watermark");

        assertEquals(3, promoter.promote("W3", Instant.now(), 1000), "refills the deficit, 2 -> 5");
        assertEquals(5, hotRows(), "back to the high watermark");
    }

    @Test
    void promoteHonoursTheEngineLimitWhenItIsSmallerThanTheDeficit() {
        enqueueAll("W4", 40);
        JpaBacklogPromoter promoter = windowed(10, 20);

        assertEquals(4, promoter.promote("W4", Instant.now(), 4), "capped by limit, not by the deficit of 20");
        assertEquals(4, promoter.promote("W4", Instant.now(), 4), "level 4 is still below the low watermark of 10");
        assertEquals(8, hotRows());
    }

    @Test
    void rejectsAWindowThatCouldNeverPromoteAnything() {
        assertThrows(IllegalArgumentException.class, () -> windowed(0, 100), "a zero low watermark never promotes");
        assertThrows(IllegalArgumentException.class, () -> windowed(-1, 100), "nor a negative one");
        assertThrows(IllegalArgumentException.class, () -> windowed(100, 99), "nor an inverted window");
    }

    @Test
    void acceptsAWindowWithBothMarksEqual() {
        enqueueAll("W5", 10);

        assertEquals(4, windowed(4, 4).promote("W5", Instant.now(), 1000));
        assertEquals(4, hotRows());
    }

    @Test
    void rowsInsideTheirRetryBackoffDoNotCountTowardsTheWindow() {
        PartitionedTaskLedger backingOff = new PartitionedTaskLedger(taskRepository, inFlightRepository,
                transactionTemplate, () -> "node-1",
                new ExponentialBackoffRetryPolicy(3, Duration.ofMinutes(10), Duration.ofMinutes(10)),
                Duration.ofMinutes(5), Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(10),
                Duration.ofSeconds(60));
        JpaBacklogPromoter promoter = windowed(backingOff, 2, 2);

        enqueueAll("B", 10);
        assertEquals(2, promoter.promote("B", Instant.now(), 1000));
        assertEquals(2, backingOff.countClaimable(Instant.now()), "window filled");

        List<String> promoted = promotedIds("B");
        transactionTemplate.executeWithoutResult(status -> {
            for (String id : promoted) {
                ledgerClaimAndRetry(backingOff, new TaskRef("B", id, P));
            }
        });

        assertEquals(2, hotRows(), "a retry keeps its hot row — the rows are still on the table");
        assertEquals(0, backingOff.countClaimable(Instant.now()),
                "but none is claimable: next_retry_at is ten minutes out");

        assertEquals(2, promoter.promote("B", Instant.now(), 1000),
                "so as far as the poller is concerned the window is empty, and promotion refills it");
        assertEquals(4, hotRows(),
                "and tm_in_flight now exceeds the window — backed-off retries sit on top of it, by design");
    }

    private List<String> promotedIds(String taskType) {
        return inFlightRepository.findAll().stream().filter(r -> r.getTaskType().equals(taskType))
                .map(r -> r.getTaskId()).sorted().toList();
    }

    private void ledgerClaimAndRetry(PartitionedTaskLedger against, TaskRef ref) {
        against.claim(ref);
        against.release(ref, ReleaseRequest.retry("BOOM", "transient failure"));
    }
}
