/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;

import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.TaskRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("stress")
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfSystemProperty(named = "spring.datasource.driver-class-name", matches = "org\\.postgresql\\.Driver")
class PostgresLargeScaleTortureTest {

    private static final String TYPE = "TORTURE_XL";
    private static final String P = "P1";
    private static final int TASKS = Integer.getInteger("taskmesh.torture.tasks", 100_000);
    private static final int NODES = Integer.getInteger("taskmesh.torture.nodes", 8);
    private static final int POLL_BATCH = 400;
    private static final int FAIL_ONE_IN = 10;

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
            String nodeId = "node-" + i;
            nodes.add(new PartitionedTaskLedger(taskRepository, inFlightRepository, tx, () -> nodeId,
                    new ExponentialBackoffRetryPolicy(3, Duration.ofMillis(1), Duration.ofMillis(1)),
                    Duration.ofMinutes(5), Duration.ofSeconds(30), Duration.ZERO, Duration.ofMinutes(10),
                    Duration.ZERO));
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

    @Test
    void aHundredThousandTasksDrainCleanlyAcrossEightNodes() throws Exception {
        Instant enqueueStart = Instant.now();
        runAcrossNodes(node -> {
            for (int i = node; i < TASKS; i += NODES) {
                TaskRef ref = partitionedRef("x" + i);
                inTx(() -> {
                    nodes.get(node).enqueue(ref);
                    promoter.onEnqueue(ref, "node-" + node);
                    return null;
                });
            }
            return null;
        });
        Duration enqueueTook = Duration.between(enqueueStart, Instant.now());
        assertEquals(TASKS, countCold(TaskStatus.QUEUED), "the whole backlog must be on disk before the drain starts");

        ConcurrentHashMap<String, Integer> terminalCount = new ConcurrentHashMap<>();
        AtomicInteger doubleTerminal = new AtomicInteger();
        AtomicLong executions = new AtomicLong();
        AtomicLong retries = new AtomicLong();
        AtomicLong claimsWon = new AtomicLong();
        AtomicLong claimsLost = new AtomicLong();
        AtomicLong claimExhausted = new AtomicLong();
        AtomicLong releaseExhausted = new AtomicLong();
        AtomicLong releaseLost = new AtomicLong();
        AtomicLong rolledFail = new AtomicLong();

        Instant drainStart = Instant.now();
        ExecutorService pool = Executors.newFixedThreadPool(NODES);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int n = 0; n < NODES; n++) {
                int idx = n;
                futures.add(pool.submit(() -> {
                    go.await();
                    PartitionedTaskLedger ledger = nodes.get(idx);
                    int handled = 0;
                    int emptyPolls = 0;
                    while (emptyPolls < 3) {
                        List<TaskRef> polled = ledger.pullPending(Instant.now(), POLL_BATCH);
                        List<TaskRef> pending = new ArrayList<>(polled);
                        java.util.Collections.shuffle(pending, ThreadLocalRandom.current());
                        if (pending.isEmpty()) {
                            emptyPolls++;
                            Thread.sleep(25);
                            continue;
                        }
                        emptyPolls = 0;
                        for (TaskRef ref : pending) {
                            ClaimOutcome claimed = inTx(() -> ledger.claim(ref));
                            if (claimed == ClaimOutcome.EXHAUSTED) {
                                claimExhausted.incrementAndGet();
                                if (terminalCount.merge(ref.taskId(), 1, Integer::sum) > 1) {
                                    doubleTerminal.incrementAndGet();
                                }
                                continue;
                            }
                            if (claimed != ClaimOutcome.WON) {
                                claimsLost.incrementAndGet();
                                continue;
                            }
                            claimsWon.incrementAndGet();
                            executions.incrementAndGet();
                            boolean fail = ThreadLocalRandom.current().nextInt(FAIL_ONE_IN) == 0;
                            ReleaseRequest request = fail ? ReleaseRequest.retry("BOOM", "transient at scale")
                                    : ReleaseRequest.completed();
                            ReleaseOutcome outcome = inTx(() -> ledger.release(ref, request));
                            if (fail) {
                                rolledFail.incrementAndGet();
                            }
                            if (outcome == ReleaseOutcome.LOST_OWNERSHIP) {
                                releaseLost.incrementAndGet();
                            } else if (outcome == ReleaseOutcome.OK && fail) {
                                retries.incrementAndGet();
                            } else {
                                if (outcome == ReleaseOutcome.EXHAUSTED) {
                                    releaseExhausted.incrementAndGet();
                                }
                                if (terminalCount.merge(ref.taskId(), 1, Integer::sum) > 1) {
                                    doubleTerminal.incrementAndGet();
                                }
                            }
                            handled++;
                        }
                    }
                    return handled;
                }));
            }
            go.countDown();
            for (Future<Integer> f : futures) {
                f.get(20, TimeUnit.MINUTES);
            }
        } finally {
            pool.shutdownNow();
        }
        Duration drainTook = Duration.between(drainStart, Instant.now());

        long completed = countCold(TaskStatus.COMPLETED);
        long failed = countCold(TaskStatus.FAILED);
        long stillQueued = countCold(TaskStatus.QUEUED);
        long hotLeft = inFlightRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.CLAIMED).size()
                + inFlightRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.RELEASED).size()
                + inFlightRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.YIELDED).size()
                + inFlightRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.QUEUED).size();

        System.out.printf("%n[torture-xl] %d tasks | enqueue %ds | drain %ds | %d nodes%n"
                + "  claims: won=%d lost=%d exhausted-at-claim=%d%n"
                + "  rolls:  failed=%d (%.1f%% of won claims)  retries-accepted=%d  exhausted-at-release=%d  lost-ownership=%d%n"
                + "  rate:   %.0f executions/s%n", TASKS, enqueueTook.toSeconds(), drainTook.toSeconds(), NODES,
                claimsWon.get(), claimsLost.get(), claimExhausted.get(), rolledFail.get(),
                100.0 * rolledFail.get() / Math.max(1, claimsWon.get()), retries.get(), releaseExhausted.get(),
                releaseLost.get(), executions.get() / Math.max(1.0, drainTook.toMillis() / 1000.0));

        assertEquals(0, doubleTerminal.get(), "no task may reach a terminal outcome twice");
        assertEquals(0, stillQueued, "the backlog must be fully drained");
        assertEquals(0, hotLeft, "a terminal outcome deletes the hot row — none may be stranded");
        assertEquals(TASKS, completed + failed, "every task must end terminal exactly once, and none may be lost");
        assertEquals(TASKS, terminalCount.size(), "…and the drain loop must have seen each of them terminate");
        assertTrue(retries.get() > 0, "the retry path must actually have been exercised at this scale");
        assertTrue(executions.get() >= TASKS + retries.get(),
                "every task ran at least once, plus one extra execution per retry");

        assertTrue(failed < TASKS / 100, "far more exhaustions than four independent 1-in-10 failures can explain: "
                + failed + " of " + TASKS + " — suspect the harness, not the ledger");
        for (var row : taskRepository.findByTaskTypeAndStatus(TYPE, TaskStatus.FAILED)) {
            assertEquals(3, row.getRetryCount(),
                    "an exhausted task burned exactly max_retries retries, no more and no fewer");
        }
    }

    private <T> List<T> runAcrossNodes(java.util.function.IntFunction<T> body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(NODES);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int n = 0; n < NODES; n++) {
                int idx = n;
                futures.add(pool.submit(() -> {
                    go.await();
                    return body.apply(idx);
                }));
            }
            go.countDown();
            List<T> out = new ArrayList<>();
            for (Future<T> f : futures) {
                out.add(f.get(20, TimeUnit.MINUTES));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    private static TaskRef partitionedRef(String taskId) {
        return new TaskRef(TYPE, taskId, P);
    }

    private long countCold(TaskStatus status) {
        return taskRepository.findByTaskTypeAndStatus(TYPE, status).size();
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
