/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pro;

import com.palmyralabs.taskmesh.pro.entity.TaskId;
import com.palmyralabs.taskmesh.pro.entity.TaskStatus;
import com.palmyralabs.taskmesh.pro.entity.TmInFlightEntity;
import com.palmyralabs.taskmesh.pro.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.pro.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.pro.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.RenewOutcome;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
class MultiNodeTaskLedgerTest {

    @Autowired
    private TmTaskRepository taskRepository;

    @Autowired
    private TmInFlightRepository inFlightRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;
    private MultiNodeTaskLedger node1;
    private MultiNodeTaskLedger node2;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        node1 = ledgerFor("node-1");
        node2 = ledgerFor("node-2");
    }

    private MultiNodeTaskLedger ledgerFor(String nodeId) {
        return new MultiNodeTaskLedger(taskRepository, inFlightRepository, transactionTemplate, () -> nodeId,
                new ExponentialBackoffRetryPolicy(3, Duration.ofMillis(1), Duration.ofMillis(1)), Duration.ofMinutes(5),
                Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(10), Duration.ofSeconds(60));
    }

    private TmInFlightEntity inFlightRow(TaskRef taskRef) {
        return inFlightRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId())).orElseThrow();
    }

    private TmTaskEntity taskRow(TaskRef taskRef) {
        return taskRepository.findById(new TaskId(taskRef.taskType(), taskRef.taskId())).orElseThrow();
    }

    private void backdateUpdatedAt(TaskRef taskRef, Instant when) {
        transactionTemplate.executeWithoutResult(status -> {
            TmInFlightEntity row = inFlightRow(taskRef);
            row.setUpdatedAt(when);
            row.setNextRetryAt(Instant.EPOCH);
            inFlightRepository.save(row);
        });
    }

    private void killOwner(TaskRef taskRef) {
        transactionTemplate.executeWithoutResult(status -> {
            TmInFlightEntity row = inFlightRow(taskRef);
            row.setLeaseExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
            row.setNextRetryAt(Instant.EPOCH);
            inFlightRepository.save(row);
        });
    }

    private void expireLease(TaskRef taskRef) {
        transactionTemplate.executeWithoutResult(status -> {
            TmInFlightEntity row = inFlightRow(taskRef);
            row.setLeaseExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
            inFlightRepository.save(row);
        });
    }

    @Test
    void claimWinsForFirstNodeAndLosesForSecond() {
        TaskRef taskRef = new TaskRef("T", "1");
        node1.enqueue(taskRef);

        assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
        assertEquals(ClaimOutcome.LOST, node2.claim(taskRef));
    }

    @Test
    void completedReleaseMakesTaskUnclaimableAgainAndDeletesHotRow() {
        TaskRef taskRef = new TaskRef("T", "2");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.completed()));
        assertEquals(ClaimOutcome.LOST, node2.claim(taskRef));

        assertEquals(TaskStatus.COMPLETED, taskRow(taskRef).getStatus());
        assertTrue(inFlightRepository.findById(new TaskId("T", "2")).isEmpty(),
                "terminal release must delete the hot row");
    }

    @Test
    void doubleReleaseOfTheSameTaskReportsLostOwnershipTheSecondTime() {
        TaskRef taskRef = new TaskRef("T", "24");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.completed()));
        assertEquals(ReleaseOutcome.LOST_OWNERSHIP, node1.release(taskRef, ReleaseRequest.completed()),
                "a second release of an already-terminal task must not silently succeed or throw");
    }

    @Test
    void releaseFromANodeThatNeverHeldTheClaimReportsLostOwnershipAndDoesNotTouchTheHolder() {
        TaskRef taskRef = new TaskRef("T", "25");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertEquals(ReleaseOutcome.LOST_OWNERSHIP, node2.release(taskRef, ReleaseRequest.completed()),
                "a node that never held the claim must not be able to release it");

        TmInFlightEntity hot = inFlightRow(taskRef);
        assertEquals(TaskStatus.CLAIMED, hot.getStatus());
        assertEquals("node-1", hot.getNodeId());
        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.completed()),
                "node-1's real release must still work after node-2's bogus attempt");
    }

    @Test
    void rerunThrowsForATaskCurrentlyBackingOffMidRetry() {
        TaskRef taskRef = new TaskRef("T", "26");
        node1.enqueue(taskRef);
        node1.claim(taskRef);
        node1.release(taskRef, ReleaseRequest.retry("BOOM", "transient"));

        assertEquals(TaskStatus.RELEASED, inFlightRow(taskRef).getStatus(), "sanity: hot row is RELEASED, not CLAIMED");
        assertThrows(IllegalStateException.class, () -> node1.rerun(taskRef),
                "rerun must refuse a RELEASED (mid-backoff) task too, not just a CLAIMED one — "
                        + "its hot row still exists and is still alive in the ordinary retry cycle");
    }

    @Test
    void renewAfterAnotherNodeStealsTheClaimReportsLost() {
        TaskRef taskRef = new TaskRef("T", "27");
        node1.enqueue(taskRef);
        node1.claim(taskRef);
        backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(20)));
        assertEquals(ClaimOutcome.WON, node2.claim(taskRef), "node-2 steals the now-stale claim");

        assertEquals(RenewOutcome.LOST, node1.renew(taskRef),
                "node-1's heartbeat must recognize it no longer owns this task");
    }

    @Test
    void reEnqueueingAnAlreadyClaimedTaskDoesNotDisturbTheActiveClaim() {
        TaskRef taskRef = new TaskRef("T", "28");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        node2.enqueue(taskRef);

        TmInFlightEntity hot = inFlightRow(taskRef);
        assertEquals(TaskStatus.CLAIMED, hot.getStatus(),
                "re-enqueue must not reset an in-flight claim back to QUEUED");
        assertEquals("node-1", hot.getNodeId());
        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.completed()),
                "node-1 must still be able to complete its claim after the redundant enqueue");
    }

    @Test
    void retryReleaseSetsReleasedStatusAndSameNodeCanReclaimWithinAffinity() {
        TaskRef taskRef = new TaskRef("T", "3");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.retry("TRANSIENT", "boom")));

        TmInFlightEntity row = inFlightRow(taskRef);
        assertEquals(TaskStatus.RELEASED, row.getStatus());
        assertEquals("node-1", row.getNodeId(), "node_id must NOT be cleared on requeue — it's the affinity key");
        assertEquals(TaskStatus.QUEUED, taskRow(taskRef).getStatus(),
                "cold row stays QUEUED throughout — CLAIMED/RELEASED never appear there");

        assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
    }

    @Test
    void retryReleaseBlocksOtherNodesWithinAffinityWindow() {
        TaskRef taskRef = new TaskRef("T", "4");
        node1.enqueue(taskRef);
        node1.claim(taskRef);
        node1.release(taskRef, ReleaseRequest.retry("TRANSIENT", "boom"));

        assertEquals(ClaimOutcome.LOST, node2.claim(taskRef));
    }

    @Test
    void retryReleaseAllowsOtherNodesOnceAffinityExpires() {
        TaskRef taskRef = new TaskRef("T", "5");
        node1.enqueue(taskRef);
        node1.claim(taskRef);
        node1.release(taskRef, ReleaseRequest.retry("TRANSIENT", "boom"));

        backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));

        assertEquals(ClaimOutcome.WON, node2.claim(taskRef));
    }

    @Test
    void staleClaimIsStolenAfterClaimTimeout() {
        TaskRef taskRef = new TaskRef("T", "6");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(20)));

        assertEquals(ClaimOutcome.WON, node2.claim(taskRef));
    }

    @Test
    void freshClaimIsNotStealableBeforeClaimTimeout() {
        TaskRef taskRef = new TaskRef("T", "7");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertEquals(ClaimOutcome.LOST, node2.claim(taskRef));
    }

    @Test
    void exhaustionEscalatesToFailedAndDeletesHotRow() {
        TaskRef taskRef = new TaskRef("T", "8");
        node1.enqueue(taskRef);

        for (int i = 0; i < 3; i++) {
            node1.claim(taskRef);
            assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.retry("BOOM", "fail " + i)));
            backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));
        }
        node1.claim(taskRef);
        assertEquals(ReleaseOutcome.EXHAUSTED, node1.release(taskRef, ReleaseRequest.retry("BOOM", "final fail")));

        assertEquals(TaskStatus.FAILED, taskRow(taskRef).getStatus());
        assertTrue(inFlightRepository.findById(new TaskId("T", "8")).isEmpty(),
                "exhaustion is terminal — hot row must be deleted");
    }

    @Test
    void pullPendingMirrorsClaimEligibilityForTheQueryingNode() {
        TaskRef queued = new TaskRef("T", "9");
        TaskRef claimedByNode1Fresh = new TaskRef("T", "10");
        TaskRef claimedByNode1Stale = new TaskRef("T", "11");
        TaskRef releasedByNode1Fresh = new TaskRef("T", "12");
        TaskRef releasedByNode1Stale = new TaskRef("T", "13");

        for (TaskRef ref : List.of(queued, claimedByNode1Fresh, claimedByNode1Stale, releasedByNode1Fresh,
                releasedByNode1Stale)) {
            node1.enqueue(ref);
        }

        node1.claim(claimedByNode1Fresh);
        node1.claim(claimedByNode1Stale);
        backdateUpdatedAt(claimedByNode1Stale, Instant.now().minus(Duration.ofMinutes(20)));

        node1.claim(releasedByNode1Fresh);
        node1.release(releasedByNode1Fresh, ReleaseRequest.retry("X", "x"));

        node1.claim(releasedByNode1Stale);
        node1.release(releasedByNode1Stale, ReleaseRequest.retry("X", "x"));
        backdateUpdatedAt(releasedByNode1Stale, Instant.now().minus(Duration.ofMinutes(5)));

        backdateUpdatedAt(queued, Instant.now().minus(Duration.ofMinutes(5)));

        List<TaskRef> node2Pending = node2.pullPending(Instant.now(), 100);

        assertTrue(node2Pending.contains(queued), "QUEUED past its reservation window is open to any node");
        assertTrue(node2Pending.contains(claimedByNode1Stale), "stale claim (past claimTimeout) must be stealable");
        assertTrue(node2Pending.contains(releasedByNode1Stale), "released past affinity must be open to any node");
        assertFalse(node2Pending.contains(claimedByNode1Fresh), "fresh claim by another node must not be offered");
        assertFalse(node2Pending.contains(releasedByNode1Fresh),
                "released within affinity must not be offered to another node");
    }

    @Test
    void enqueueIsIdempotentAndDoesNotResetAnInProgressRow() {
        TaskRef taskRef = new TaskRef("T", "14");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        node1.enqueue(taskRef);

        TmInFlightEntity row = inFlightRow(taskRef);
        assertEquals(TaskStatus.CLAIMED, row.getStatus());
        assertEquals("node-1", row.getNodeId());
        assertEquals(TaskStatus.QUEUED, taskRow(taskRef).getStatus());
    }

    @Test
    void enqueueCreatesBothColdAndHotRowsTogether() {
        TaskRef taskRef = new TaskRef("T", "15");
        node1.enqueue(taskRef);

        assertEquals(TaskStatus.QUEUED, taskRow(taskRef).getStatus());
        Optional<TmInFlightEntity> hot = inFlightRepository.findById(new TaskId("T", "15"));
        assertTrue(hot.isPresent(), "enqueue must create the hot row eagerly, not lazily on first claim");
        assertEquals(TaskStatus.QUEUED, hot.get().getStatus(),
                "the hot row is reserved (QUEUED) to the enqueuing node");
        assertEquals("node-1", hot.get().getNodeId(), "reservation keys on the enqueuing node's id");
    }

    @Test
    void reservedQueuedIsNotStealableByAnotherNodeWithinReservationWindow() {
        TaskRef taskRef = new TaskRef("T", "16");
        node1.enqueue(taskRef);

        assertEquals(ClaimOutcome.LOST, node2.claim(taskRef),
                "a fresh reservation must not be stealable by another node");
        assertEquals(ClaimOutcome.WON, node1.claim(taskRef), "the reserving node claims its own work immediately");
    }

    @Test
    void reservedQueuedBecomesStealableAfterReservationWindow() {
        TaskRef taskRef = new TaskRef("T", "17");
        node1.enqueue(taskRef);

        backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));

        assertEquals(ClaimOutcome.WON, node2.claim(taskRef),
                "past the reservation window, any node may steal a still-QUEUED row");
    }

    @Test
    void rerunRecreatesTheHotRowForATerminallyFailedTaskAndMakesItClaimableAgain() {
        TaskRef taskRef = new TaskRef("T", "18");
        node1.enqueue(taskRef);
        node1.claim(taskRef);
        node1.release(taskRef, ReleaseRequest.failedTerminal("BOOM", "dead"));

        assertEquals(TaskStatus.FAILED, taskRow(taskRef).getStatus());
        assertEquals(1, taskRow(taskRef).getAttemptCount(), "cold snapshot holds the attempt that just ran");
        assertEquals(0, taskRow(taskRef).getRetryCount(),
                "it failed terminally on its first execution \u2014 no retries burned");
        assertTrue(inFlightRepository.findById(new TaskId("T", "18")).isEmpty(), "terminal deleted the hot row");

        node1.rerun(taskRef);

        TmInFlightEntity hot = inFlightRow(taskRef);
        assertEquals(TaskStatus.QUEUED, hot.getStatus(), "rerun recreates the hot row, reserved and QUEUED");
        assertEquals(2, hot.getAttemptCount(), "seeded from cold's attempt_count (1) + 1 — the next attempt is #2");
        assertEquals(-1, hot.getRetryCount(),
                "and the inner counter restarts for the new attempt — the first claim bills it to 0");
        assertEquals(TaskStatus.QUEUED, taskRow(taskRef).getStatus(), "cold row forced back to QUEUED");
        assertEquals(ClaimOutcome.WON, node1.claim(taskRef), "reran task is claimable again");
    }

    @Test
    void rerunThrowsWhenAHotRowAlreadyExists() {
        TaskRef taskRef = new TaskRef("T", "23");
        node1.enqueue(taskRef);
        node1.claim(taskRef);

        assertThrows(IllegalStateException.class, () -> node1.rerun(taskRef),
                "rerun must refuse a task that's still alive in the ordinary claim/retry cycle");
        assertEquals(TaskStatus.CLAIMED, inFlightRow(taskRef).getStatus(), "the live hot row must be untouched");
    }

    @Test
    void rerunAfterExhaustionOpensANewAttemptWithAFullFreshRetryBudget() {
        TaskRef taskRef = new TaskRef("T", "22");
        node1.enqueue(taskRef);

        for (int i = 0; i < 3; i++) {
            node1.claim(taskRef);
            assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.retry("BOOM", "fail " + i)));
            backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));
        }
        node1.claim(taskRef);
        assertEquals(ReleaseOutcome.EXHAUSTED, node1.release(taskRef, ReleaseRequest.retry("BOOM", "final fail")));

        assertEquals(1, taskRow(taskRef).getAttemptCount(),
                "automatic retry never moves the outer counter \u2014 still attempt 1");
        assertEquals(3, taskRow(taskRef).getRetryCount(), "the cold snapshot records the 3 retries actually burned");
        assertTrue(inFlightRepository.findById(new TaskId("T", "22")).isEmpty(), "exhaustion deleted the hot row");

        node1.rerun(taskRef);

        assertEquals(new AttemptCounters(2, -1), node1.counters(taskRef),
                "rerun opens attempt 2 with the inner counter reset to 'no execution yet'");
        assertEquals(2, inFlightRow(taskRef).getAttemptCount());
        assertEquals(-1, inFlightRow(taskRef).getRetryCount());

        for (int i = 0; i < 3; i++) {
            assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
            assertEquals(i, inFlightRow(taskRef).getRetryCount(), "each claim of attempt 2 bills one unit");
            assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.retry("BOOM", "again " + i)),
                    "attempt 2 must get the full retry budget, not inherit attempt 1's exhausted one");
            backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));
        }
        assertEquals(2, inFlightRow(taskRef).getAttemptCount(), "the outer counter stays put across a whole retry run");
        node1.claim(taskRef);
        assertEquals(ReleaseOutcome.EXHAUSTED, node1.release(taskRef, ReleaseRequest.retry("BOOM", "done")),
                "and the fresh budget is the same size, not unbounded");
    }

    @Test
    void aTaskWhoseExecutionsKeepDyingIsTerminatedAtClaimTime() {
        TaskRef taskRef = new TaskRef("T", "36");
        node1.enqueue(taskRef);

        for (int i = 0; i <= 3; i++) {
            assertEquals(ClaimOutcome.WON, node1.claim(taskRef), "execution " + i + " must be admitted");
            assertEquals(i, inFlightRow(taskRef).getRetryCount());
            killOwner(taskRef);
        }

        assertEquals(ClaimOutcome.EXHAUSTED, node1.claim(taskRef),
                "the budget is spent, so the claim terminates the task rather than starting a 5th execution");

        assertTrue(inFlightRepository.findById(new TaskId("T", "36")).isEmpty(),
                "exhaustion is terminal — the hot row must be deleted, exactly as on the release path");
        TmTaskEntity coldRow = taskRow(taskRef);
        assertEquals(TaskStatus.FAILED, coldRow.getStatus());
        assertEquals("RETRY_BUDGET_EXHAUSTED", coldRow.getReasonCode());
        assertEquals(1, coldRow.getAttemptCount());
        assertEquals(3, coldRow.getRetryCount(),
                "the snapshot records the last ordinal that actually ran, not the one that never started");
    }

    @Test
    void totalExecutionBudgetIsUnchangedByTheCounterSplit() {
        TaskRef taskRef = new TaskRef("T", "33");
        node1.enqueue(taskRef);

        int executions = 0;
        ReleaseOutcome outcome;
        while (true) {
            assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
            executions++;
            outcome = node1.release(taskRef, ReleaseRequest.retry("BOOM", "fail " + executions));
            if (outcome != ReleaseOutcome.OK) {
                break;
            }
            backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(5)));
        }

        assertEquals(ReleaseOutcome.EXHAUSTED, outcome);
        assertEquals(4, executions, "max_retries=3 allows the initial execution plus 3 retries");
    }

    @Test
    void yieldReturnsWorkWithoutConsumingBudgetOrSettingABackoffGate() {
        TaskRef taskRef = new TaskRef("T", "34");
        node1.enqueue(taskRef);

        assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
        assertEquals(0, inFlightRow(taskRef).getRetryCount(), "the first claim bills the counter up to 0 (D33)");
        assertEquals(ReleaseOutcome.OK, node1.release(taskRef, ReleaseRequest.retry("BOOM", "once")));
        assertEquals(0, inFlightRow(taskRef).getRetryCount(), "release does not bill — claim does");
        assertNotNull(inFlightRow(taskRef).getNextRetryAt(), "but a retry does set the backoff gate");

        assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
        assertEquals(1, inFlightRow(taskRef).getRetryCount(), "the retry's own claim bills it");
        assertEquals(ReleaseOutcome.OK,
                node1.release(taskRef, ReleaseRequest.yielded("PAUSE_REQUESTED", "cooperative pause")));

        TmInFlightEntity hot = inFlightRow(taskRef);
        assertEquals(TaskStatus.YIELDED, hot.getStatus(), "a yield parks the row in its own status, not QUEUED");
        assertEquals(1, hot.getAttemptCount(), "a yield is not a new attempt");
        assertEquals(1, hot.getRetryCount(), "a yield consumes no retry budget");
        assertFalse(hot.getNextRetryAt().isAfter(Instant.now()),
                "a yield leaves no future backoff gate — it must be immediately claimable");
        assertEquals(ClaimOutcome.WON, node1.claim(taskRef), "immediately re-claimable after a yield");
        assertEquals(1, inFlightRow(taskRef).getRetryCount(),
                "and resuming a yield is the one claim that bills nothing — it is the same execution");
    }

    @Test
    void reclaimingAnExpiredLeaseBillsTheExecutionThatSilentlyDied() {
        TaskRef taskRef = new TaskRef("T", "35");
        node1.enqueue(taskRef);

        assertEquals(ClaimOutcome.WON, node1.claim(taskRef));
        assertEquals(0, inFlightRow(taskRef).getRetryCount(),
                "an ordinary claim bills nothing \u2014 the first execution is retry 0");

        expireLease(taskRef);
        backdateUpdatedAt(taskRef, Instant.now().minus(Duration.ofMinutes(30)));
        assertEquals(ClaimOutcome.WON, node2.claim(taskRef));

        assertEquals(1, inFlightRow(taskRef).getRetryCount(),
                "without this, a task that can never finish inside one lease retries forever, "
                        + "never reaching a terminal state and never surfacing as a failure");
        assertEquals(1, inFlightRow(taskRef).getAttemptCount(), "a reclaim is still the same attempt");
    }

    @Test
    void rerunIsANoOpForANeverEnqueuedTask() {
        TaskRef unknown = new TaskRef("T", "19");
        node1.rerun(unknown);

        assertTrue(inFlightRepository.findById(new TaskId("T", "19")).isEmpty(),
                "rerun must not fabricate a hot row without a cold ledger row (pair invariant)");
    }
}
