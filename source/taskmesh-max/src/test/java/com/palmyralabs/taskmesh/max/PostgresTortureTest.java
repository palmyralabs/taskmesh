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
import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.TaskRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfSystemProperty(named = "spring.datasource.driver-class-name", matches = "org\\.postgresql\\.Driver")
class PostgresTortureTest {

    private static final String TYPE = "TORTURE";
    private static final String P = "P1";
    private static final int NODES = 8;
    private static final int TASKS = 300;

    @Autowired
    private TmTaskRepository taskRepository;
    @Autowired
    private TmInFlightRepository inFlightRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private TransactionTemplate tx;
    private NoopBacklogPromoter promoter;
    private List<PartitionedTaskLedger> nodes;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        promoter = new NoopBacklogPromoter(taskRepository, inFlightRepository, tx);
        nodes = new ArrayList<>();
        for (int i = 0; i < NODES; i++) {
            nodes.add(ledgerFor("node-" + i, 3));
        }
        wipe();
    }

    @AfterEach
    void tearDown() {
        wipe();
    }

    private void wipe() {
        tx.executeWithoutResult(status -> {
            em.createQuery("DELETE FROM TmInFlightEntity f WHERE f.taskType = :t").setParameter("t", TYPE)
                    .executeUpdate();
            em.createQuery("DELETE FROM TmTaskEntity t WHERE t.taskType = :t").setParameter("t", TYPE).executeUpdate();
        });
    }

    private PartitionedTaskLedger ledgerFor(String nodeId, int maxRetries) {
        return new PartitionedTaskLedger(taskRepository, inFlightRepository, tx, () -> nodeId,
                new ExponentialBackoffRetryPolicy(maxRetries, Duration.ofMillis(1), Duration.ofMillis(1)),
                Duration.ofMinutes(5), Duration.ofSeconds(30), Duration.ZERO, Duration.ofMinutes(10), Duration.ZERO);
    }

    private void enqueue(TaskRef ref) {
        inTx(() -> {
            nodes.get(0).enqueue(ref);
            promoter.onEnqueue(ref, "node-0");
            return null;
        });
    }

    private static TaskRef partitionedRef(String taskId) {
        return new TaskRef(TYPE, taskId, P);
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private <T> List<T> runConcurrently(int threads, java.util.function.IntFunction<T> body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int idx = i;
                futures.add(pool.submit(() -> {
                    go.await();
                    return body.apply(idx);
                }));
            }
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(5, TimeUnit.MINUTES));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aBacklogDrainedByEightNodesLosesNothingAndDuplicatesNothing() throws Exception {
        for (int i = 0; i < TASKS; i++) {
            enqueue(partitionedRef("t" + i));
        }

        Map<String, AtomicInteger> terminalsPerTask = new ConcurrentHashMap<>();
        Set<String> doubleTerminal = ConcurrentHashMap.newKeySet();

        runConcurrently(NODES, node -> {
            PartitionedTaskLedger ledger = nodes.get(node);
            int drained = 0;
            for (int round = 0; round < TASKS * 2; round++) {
                List<TaskRef> pending = inTx(() -> ledger.pullPending(Instant.now(), 20));
                if (pending.isEmpty()) {
                    break;
                }
                for (TaskRef ref : pending) {
                    ClaimOutcome claimed = inTx(() -> ledger.claim(ref));
                    if (claimed != ClaimOutcome.WON) {
                        continue;
                    }
                    int roll = Math.abs((ref.taskId() + node + round).hashCode()) % 4;
                    ReleaseRequest request = switch (roll) {
                    case 0 -> ReleaseRequest.completed();
                    case 1 -> ReleaseRequest.failedTerminal("BAD", "no good");
                    case 2 -> ReleaseRequest.retry("BOOM", "again");
                    default -> ReleaseRequest.yielded("PAUSE", "handing back");
                    };
                    ReleaseOutcome outcome = inTx(() -> ledger.release(ref, request));
                    if (isTerminal(request, outcome) && terminalsPerTask
                            .computeIfAbsent(ref.taskId(), k -> new AtomicInteger()).incrementAndGet() > 1) {
                        doubleTerminal.add(ref.taskId());
                    }
                    drained++;
                }
            }
            return drained;
        });

        assertTrue(doubleTerminal.isEmpty(),
                "a task must reach a terminal outcome at most once, but these did it twice: " + doubleTerminal);

        long terminalCold = taskRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.COMPLETED).size()
                + taskRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.FAILED).size();
        assertEquals(terminalsPerTask.size(), terminalCold,
                "every terminal release must have left exactly one terminal cold row");

        for (TmTaskEntity cold : taskRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.COMPLETED)) {
            assertTrue(inFlightRepository.findById(new TaskId(TYPE, cold.getTaskId())).isEmpty(),
                    "a completed task must not still hold a hot row: " + cold.getTaskId());
            assertEquals(1, cold.getAttemptCount(), "no rerun happened, so every task stays on attempt 1");
            assertTrue(cold.getRetryCount() >= 0 && cold.getRetryCount() <= 3,
                    "retry_count must stay inside the budget, saw " + cold.getRetryCount() + " on " + cold.getTaskId());
        }
        assertEquals(TASKS, taskRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.QUEUED).size() + terminalCold,
                "no task may be lost or duplicated across the whole run");
    }

    private static boolean isTerminal(ReleaseRequest request, ReleaseOutcome outcome) {
        if (outcome != ReleaseOutcome.OK && outcome != ReleaseOutcome.EXHAUSTED) {
            return false;
        }
        return outcome == ReleaseOutcome.EXHAUSTED
                || request.disposition() == com.palmyralabs.taskmesh.api.TerminalDisposition.COMPLETED
                || request.disposition() == com.palmyralabs.taskmesh.api.TerminalDisposition.FAILED_TERMINAL;
    }

    @Test
    void everyContestedClaimHasOneWinnerAndBillsTheCounterExactlyOnce() throws Exception {
        TaskRef ref = partitionedRef("contested");
        enqueue(ref);

        for (int r = 0; r <= 3; r++) {
            final int round = r;
            List<ClaimOutcome> outcomes = runConcurrently(NODES, node -> inTx(() -> nodes.get(node).claim(ref)));

            int winner = outcomes.indexOf(ClaimOutcome.WON);
            long won = outcomes.stream().filter(o -> o == ClaimOutcome.WON).count();
            long exhausted = outcomes.stream().filter(o -> o == ClaimOutcome.EXHAUSTED).count();
            assertEquals(1, won + exhausted, "claim is the only cross-node gate: exactly one of " + NODES
                    + " nodes may take it, saw " + outcomes);

            assertEquals(1, won, "still within budget, so exactly one node must be admitted");
            assertEquals(round,
                    inFlightRepository.findById(new TaskId(TYPE, "contested")).orElseThrow().getRetryCount(),
                    "one won claim, one unit of budget: round " + round + " must land the counter on " + round);

            ReleaseOutcome released = inTx(
                    () -> nodes.get(winner).release(ref, ReleaseRequest.retry("BOOM", "r" + round)));
            if (round == 3) {
                assertEquals(ReleaseOutcome.EXHAUSTED, released, "the release path pre-empts the claim path");
                assertTrue(inFlightRepository.findById(new TaskId(TYPE, "contested")).isEmpty(), "hot row deleted");
                return;
            }
            assertEquals(ReleaseOutcome.OK, released, "still within budget at round " + round);
        }
    }

    @Test
    void aTaskWhoseNodesKeepDyingIsTerminatedExactlyOnceAndNeverOverruns() throws Exception {
        TaskRef ref = partitionedRef("dying");
        enqueue(ref);

        AtomicInteger admitted = new AtomicInteger();
        AtomicInteger terminated = new AtomicInteger();

        for (int round = 0; round < 10; round++) {
            List<ClaimOutcome> outcomes = runConcurrently(NODES, node -> inTx(() -> nodes.get(node).claim(ref)));
            outcomes.forEach(o -> {
                if (o == ClaimOutcome.WON) {
                    admitted.incrementAndGet();
                } else if (o == ClaimOutcome.EXHAUSTED) {
                    terminated.incrementAndGet();
                }
            });
            if (terminated.get() > 0) {
                break;
            }
            killLeaseAndMakeStealable(ref);
        }

        assertEquals(1, terminated.get(), "the task must be terminated exactly once, by exactly one node");
        assertEquals(4, admitted.get(),
                "max_retries=3 admits ordinals 0..3 and no more, even with eight nodes racing for every one");
        assertTrue(inFlightRepository.findById(new TaskId(TYPE, "dying")).isEmpty(), "hot row deleted");
        TmTaskEntity cold = taskRepository.findById(new PartitionedTaskId(TYPE, "dying", P)).orElseThrow();
        assertEquals(TaskStatus.FAILED, cold.getStatus());
        assertEquals("RETRY_BUDGET_EXHAUSTED", cold.getReasonCode());
        assertEquals(3, cold.getRetryCount(), "the snapshot records the last ordinal that actually ran");
    }

    @Test
    void concurrentClaimTerminationAndStaleReleaseDoNotDeadlock() throws Exception {
        AtomicInteger deadlocks = new AtomicInteger();
        AtomicInteger rounds = new AtomicInteger();

        for (int i = 0; i < 40; i++) {
            TaskRef ref = partitionedRef("lockorder-" + i);
            enqueue(ref);
            for (int r = 0; r <= 3; r++) {
                inTx(() -> nodes.get(0).claim(ref));
                killLeaseAndMakeStealable(ref);
            }

            runConcurrently(2, which -> {
                try {
                    if (which == 0) {
                        inTx(() -> nodes.get(1).claim(ref));
                    } else {
                        inTx(() -> nodes.get(0).release(ref, ReleaseRequest.completed()));
                    }
                } catch (RuntimeException e) {
                    if (isDeadlock(e)) {
                        deadlocks.incrementAndGet();
                    }
                }
                return null;
            });
            rounds.incrementAndGet();
        }

        assertEquals(40, rounds.get(), "all rounds must complete — a hang would have failed the future above");
        assertEquals(0, deadlocks.get(), "the inverted lock order must not actually deadlock in practice; "
                + deadlocks.get() + " of 40 rounds did, which would make D34's trade-off unacceptable");
    }

    private static boolean isDeadlock(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.sql.SQLException sql && "40P01".equals(sql.getSQLState())) {
                return true;
            }
            if (c.getMessage() != null && c.getMessage().contains("deadlock detected")) {
                return true;
            }
        }
        return false;
    }

    private void backdateAll() {
        tx.executeWithoutResult(status -> em
                .createQuery("UPDATE TmInFlightEntity f SET f.updatedAt = :when, f.nextRetryAt = null "
                        + "WHERE f.taskType = :t")
                .setParameter("when", Instant.now().minus(Duration.ofMinutes(30))).setParameter("t", TYPE)
                .executeUpdate());
    }

    private void killLeaseAndMakeStealable(TaskRef ref) {
        tx.executeWithoutResult(status -> em
                .createQuery("UPDATE TmInFlightEntity f SET f.leaseExpiresAt = :expired, f.updatedAt = :when, "
                        + "f.nextRetryAt = null WHERE f.taskType = :t AND f.taskId = :id")
                .setParameter("expired", Instant.now().minus(Duration.ofMinutes(1)))
                .setParameter("when", Instant.now().minus(Duration.ofMinutes(30))).setParameter("t", ref.taskType())
                .setParameter("id", ref.taskId()).executeUpdate());
    }

    @Test
    void theHarnessItselfIsActuallyRunningAgainstPostgres() {
        String url = tx.execute(status -> System.getProperty("spring.datasource.url"));
        assertFalse(url == null || !url.startsWith("jdbc:postgresql:"),
                "these tests are meaningless on H2 — url was " + url);
    }
}
