/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.api.MetricsReporter;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TerminalContext;
import com.palmyralabs.taskmesh.api.TerminalOutcome;
import com.palmyralabs.taskmesh.engine.TaskMeshEngine;
import com.palmyralabs.taskmesh.exception.NonRetryableException;
import com.palmyralabs.taskmesh.max.jpa.entity.TaskStatus;
import com.palmyralabs.taskmesh.max.jpa.repository.TmAttemptHistoryRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmAuditEventRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmControlFlagRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmHistoryEventRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmIncidentRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;
import com.palmyralabs.taskmesh.max.starter.TaskmeshProfileBuilder;
import com.palmyralabs.taskmesh.starter.BacklogPromotion;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;
import com.palmyralabs.taskmesh.starter.WorkloadProfile;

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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
import static org.junit.jupiter.api.Assertions.fail;

@Tag("stress")
@DataJpaTest(showSql = false)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfSystemProperty(named = "spring.datasource.driver-class-name", matches = "org\\.postgresql\\.Driver")
class PostgresEngineThroughputTest {

    private static final String TYPE_OK = "ENGINE_OK";
    private static final String TYPE_FAIL = "ENGINE_FAIL";
    private static final List<String> TYPES = List.of(TYPE_OK, TYPE_FAIL);

    private static final int TASKS = Integer.getInteger("taskmesh.engine.tasks", 10_000);
    private static final int NODES = Integer.getInteger("taskmesh.engine.nodes", 3);
    private static final int WORKERS = Integer.getInteger("taskmesh.engine.workers", 8);
    private static final int BATCH = Integer.getInteger("taskmesh.engine.batch", 100);
    private static final int QUEUE = Integer.getInteger("taskmesh.engine.queue", 100);
    private static final int POLL_INTERVAL_SECONDS = Integer.getInteger("taskmesh.engine.interval", 1);
    private static final int WORK_ROUNDS = Integer.getInteger("taskmesh.engine.work", 200);
    private static final long SLEEP_MILLIS = Long.getLong("taskmesh.engine.sleep", 0L);
    private static final int PARTITIONS = 8;

    private static final BacklogPromotion PROMOTION = BacklogPromotion
            .valueOf(System.getProperty("taskmesh.engine.promotion", "EAGER"));
    private static final int LOW_WATERMARK = Integer.getInteger("taskmesh.engine.lowWatermark", 500);
    private static final int HIGH_WATERMARK = Integer.getInteger("taskmesh.engine.highWatermark", 1000);
    private static final int BACKLOG_BATCH = Integer.getInteger("taskmesh.engine.backlogBatch", 500);
    private static final int BACKLOG_INTERVAL = Integer.getInteger("taskmesh.engine.backlogInterval", 1);

    private static final int FAIL_ONE_IN = 20;
    private static final int FAIL_TASKS = Math.max(1, TASKS / 50);
    private static final int MAX_RETRIES = 3;

    @Autowired
    private TmTaskRepository taskRepository;
    @Autowired
    private TmInFlightRepository inFlightRepository;
    @Autowired
    private TmHistoryEventRepository historyEventRepository;
    @Autowired
    private TmAttemptHistoryRepository attemptHistoryRepository;
    @Autowired
    private TmAuditEventRepository auditEventRepository;
    @Autowired
    private TmIncidentRepository incidentRepository;
    @Autowired
    private TmControlFlagRepository controlFlagRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private TransactionTemplate tx;
    private TogglePauseController pause;
    private MeasuredProcessor okProcessor;
    private MeasuredProcessor failProcessor;
    private CountingMetricsReporter metrics;
    private List<TaskMeshEngine> engines;
    private long peakInFlight;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        wipe();
        pause = new TogglePauseController(true);
        okProcessor = new MeasuredProcessor(TYPE_OK, WORK_ROUNDS, FAIL_ONE_IN, false);
        failProcessor = new MeasuredProcessor(TYPE_FAIL, WORK_ROUNDS, 0, true);
        metrics = new CountingMetricsReporter();
        engines = new ArrayList<>();
        for (int i = 0; i < NODES; i++) {
            engines.add(engineFor("engine-node-" + i));
        }
    }

    @AfterEach
    void tearDown() {
        if (engines != null) {
            engines.forEach(TaskMeshEngine::stop);
        }
        wipe();
    }

    private TaskMeshEngine engineFor(String nodeId) {
        TaskmeshProperties properties = new TaskmeshProperties();
        properties.setProfile(WorkloadProfile.HIGH_VOLUME);
        properties.setNodeId(nodeId);
        properties.setWorkerPoolSize(WORKERS);
        properties.setBatchSize(BATCH);
        properties.setQueueCapacity(QUEUE);
        properties.setQueryIntervalSeconds(POLL_INTERVAL_SECONDS);
        properties.setMaxRetries(MAX_RETRIES);
        properties.setBacklogPromotion(PROMOTION);
        properties.setInFlightLowWatermark(LOW_WATERMARK);
        properties.setInFlightHighWatermark(HIGH_WATERMARK);
        properties.setBacklogBatchSize(BACKLOG_BATCH);
        properties.setBacklogIntervalSeconds(BACKLOG_INTERVAL);
        return TaskmeshProfileBuilder.profile(WorkloadProfile.HIGH_VOLUME).properties(properties)
                .taskRepository(taskRepository).inFlightRepository(inFlightRepository)
                .historyEventRepository(historyEventRepository).attemptHistoryRepository(attemptHistoryRepository)
                .auditEventRepository(auditEventRepository).incidentRepository(incidentRepository)
                .controlFlagRepository(controlFlagRepository).transactionManager(transactionManager)
                .processors(List.of(okProcessor, failProcessor)).payloadProviderFactory(payloadFactory())
                .pauseController(pause)
                .retryPolicy(new ExponentialBackoffRetryPolicy(MAX_RETRIES, Duration.ofMillis(1), Duration.ofMillis(1)))
                .metricsReporter(metrics).build();
    }

    @Test
    void aBacklogDrainedByRealProcessorsThroughTheEngineIsTimedAndAccountedFor() throws Exception {
        int total = TASKS + FAIL_TASKS;

        Instant enqueueStart = Instant.now();
        runAcrossNodes(node -> {
            for (int i = node; i < TASKS; i += NODES) {
                engines.get(node).enqueue(ref(TYPE_OK, "ok-" + i));
            }
            for (int i = node; i < FAIL_TASKS; i += NODES) {
                engines.get(node).enqueue(ref(TYPE_FAIL, "fail-" + i));
            }
            return null;
        });
        Duration enqueueTook = Duration.between(enqueueStart, Instant.now());

        assertEquals(total, countCold(TaskStatus.QUEUED),
                "the whole backlog must be on disk, and still QUEUED, before the drain starts");
        assertEquals(0, okProcessor.executions.get() + failProcessor.executions.get(),
                "a paused cluster must not have executed anything during enqueue");

        long inFlightAfterEnqueue = count("select count(f) from TmInFlightEntity f where f.taskType in :types");
        peakInFlight = Math.max(peakInFlight, inFlightAfterEnqueue);

        Instant drainStart = Instant.now();
        pause.resume();
        long hotLeft = awaitDrain(Duration.ofMinutes(20));
        Duration drainTook = Duration.between(drainStart, Instant.now());

        engines.forEach(TaskMeshEngine::stop);

        long completed = countCold(TaskStatus.COMPLETED);
        long failed = countCold(TaskStatus.FAILED);
        long stillQueued = countCold(TaskStatus.QUEUED);
        long history = count("select count(h) from TmHistoryEventEntity h where h.taskType in :types");
        long incidents = count("select count(i) from TmIncidentEntity i where i.taskType in :types");
        long executions = okProcessor.executions.get() + failProcessor.executions.get();
        double drainSeconds = Math.max(0.001, drainTook.toMillis() / 1000.0);

        System.out.printf(
                "%n[engine-throughput] %s | %s promotion | %d tasks (%d ok + %d always-fail) | %d nodes x %d workers, queue %d, batch %d, %d SHA-256 rounds + 0-%dms random sleep/execution%n"
                        + "  promotion: %s%n" + "  in-flight: after enqueue=%d  peak during drain=%d%n"
                        + "  enqueue:   %.1fs  (%.0f tasks/s)%n"
                        + "  drain:     %.1fs  (%.0f tasks/s, %.0f executions/s)%n" + "  TOTAL:     %.1fs%n"
                        + "  processor: executions=%d  onStart=%d  retried-executions=%d  rerun-signals=%d%n"
                        + "  terminal:  onTerminal COMPLETED=%d FAILED=%d  double-terminal=%d%n"
                        + "  engine:    claimed=%d completed=%d retried=%d failed=%d%n"
                        + "  db:        cold COMPLETED=%d FAILED=%d QUEUED=%d | hot left=%d | history=%d | incidents=%d%n",
                tierName(), PROMOTION, total, TASKS, FAIL_TASKS, NODES, WORKERS, QUEUE, BATCH, WORK_ROUNDS,
                SLEEP_MILLIS,
                PROMOTION == BacklogPromotion.THROTTLED ? String.format("window %d..%d per node, %d rows every %ds",
                        LOW_WATERMARK, HIGH_WATERMARK, BACKLOG_BATCH, BACKLOG_INTERVAL)
                        : "hot row written eagerly at enqueue",
                inFlightAfterEnqueue, peakInFlight, enqueueTook.toMillis() / 1000.0,
                total / Math.max(0.001, enqueueTook.toMillis() / 1000.0), drainSeconds, total / drainSeconds,
                executions / drainSeconds, (enqueueTook.toMillis() + drainTook.toMillis()) / 1000.0, executions,
                okProcessor.starts.get() + failProcessor.starts.get(), executions - total,
                okProcessor.rerunSignals.get() + failProcessor.rerunSignals.get(),
                okProcessor.terminalCompleted.get() + failProcessor.terminalCompleted.get(),
                okProcessor.terminalFailed.get() + failProcessor.terminalFailed.get(),
                okProcessor.doubleTerminal.get() + failProcessor.doubleTerminal.get(), metrics.claimed.get(),
                metrics.completed.get(), metrics.retried.get(), metrics.failed.get(), completed, failed, stillQueued,
                hotLeft, history, incidents);

        assertEquals(0, hotLeft, "a terminal outcome deletes the hot row — none may be stranded");
        assertEquals(0, stillQueued, "the backlog must be fully drained");
        assertEquals(total, completed + failed, "every task must end terminal exactly once, and none may be lost");
        assertEquals(0, okProcessor.doubleTerminal.get() + failProcessor.doubleTerminal.get(),
                "onTerminal must fire at most once per task");
        assertEquals(total,
                okProcessor.terminalCompleted.get() + failProcessor.terminalCompleted.get()
                        + okProcessor.terminalFailed.get() + failProcessor.terminalFailed.get(),
                "onTerminal must fire for every task — a consumer projection that misses one diverges silently");
        assertEquals(0, okProcessor.rerunSignals.get() + failProcessor.rerunSignals.get(),
                "nothing was re-run, so no processor may have seen the D33 rerun signal");

        assertEquals(FAIL_TASKS, failProcessor.terminalFailed.get(),
                "every always-failing task must reach terminal FAILED exactly once");
        assertEquals(FAIL_TASKS, failProcessor.executions.get(), "a non-retryable failure must not be retried");
        assertTrue(incidents >= FAIL_TASKS, "each terminal failure opens an incident: " + incidents);

        long okFailed = okProcessor.terminalFailed.get();
        assertTrue(okFailed <= Math.max(1, TASKS / 1000), "far more exhaustions than " + (MAX_RETRIES + 1)
                + " independent 1-in-" + FAIL_ONE_IN + " failures can explain: " + okFailed + " of " + TASKS);
        assertTrue(executions > total, "the retry path must actually have been exercised");
        assertEquals(executions, okProcessor.starts.get() + failProcessor.starts.get(),
                "onStart fires exactly once per execution");
        assertTrue(history >= executions, "every execution writes at least a STARTED history event");
    }

    private long awaitDrain(Duration budget) throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (true) {
            long hot = count("select count(f) from TmInFlightEntity f where f.taskType in :types");
            long queued = countCold(TaskStatus.QUEUED);
            peakInFlight = Math.max(peakInFlight, hot);
            if (hot == 0 && queued == 0) {
                return hot;
            }
            if (System.nanoTime() > deadline) {
                fail("drain did not finish inside " + budget + " — " + hot + " hot rows, " + queued + " still QUEUED");
            }
            Thread.sleep(100);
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

    private void wipe() {
        tx.executeWithoutResult(status -> {
            em.createQuery("DELETE FROM TmInFlightEntity f WHERE f.taskType IN :types").setParameter("types", TYPES)
                    .executeUpdate();
            em.createQuery("DELETE FROM TmTaskEntity t WHERE t.taskType IN :types").setParameter("types", TYPES)
                    .executeUpdate();
            em.createQuery("DELETE FROM TmHistoryEventEntity h WHERE h.taskType IN :types").setParameter("types", TYPES)
                    .executeUpdate();
            em.createQuery("DELETE FROM TmAttemptHistoryEntity a WHERE a.taskType IN :types")
                    .setParameter("types", TYPES).executeUpdate();
            em.createQuery("DELETE FROM TmIncidentEntity i WHERE i.taskType IN :types").setParameter("types", TYPES)
                    .executeUpdate();
            em.createQuery("DELETE FROM TmAuditEventEntity e WHERE e.taskType IN :types").setParameter("types", TYPES)
                    .executeUpdate();
        });
    }

    private long count(String jpql) {
        return tx.execute(status -> em.createQuery(jpql, Long.class).setParameter("types", TYPES).getSingleResult());
    }

    private long countCold(TaskStatus status) {
        return tx.execute(s -> em
                .createQuery("select count(t) from TmTaskEntity t where t.taskType in :types and t.status = :status",
                        Long.class)
                .setParameter("types", TYPES).setParameter("status", status).getSingleResult());
    }

    private TaskRef ref(String type, String id) {
        return new TaskRef(type, id, "P" + (Math.abs(id.hashCode()) % PARTITIONS));
    }

    private String tierName() {
        return "taskmesh-max";
    }

    private PayloadProviderFactory payloadFactory() {
        return taskType -> taskRef -> "payload-for-" + taskRef.taskId();
    }

    static final class TogglePauseController implements PauseController {
        private volatile boolean paused;

        TogglePauseController(boolean paused) {
            this.paused = paused;
        }

        @Override
        public boolean isPauseRequested() {
            return paused;
        }

        @Override
        public void requestPause() {
            paused = true;
        }

        @Override
        public void resume() {
            paused = false;
        }
    }

    static final class MeasuredProcessor implements TaskProcessor {
        private final String taskType;
        private final int workRounds;
        private final int failOneIn;
        private final boolean alwaysFailHard;

        final AtomicLong executions = new AtomicLong();
        final AtomicLong starts = new AtomicLong();
        final AtomicLong terminalCompleted = new AtomicLong();
        final AtomicLong terminalFailed = new AtomicLong();
        final AtomicInteger doubleTerminal = new AtomicInteger();
        final AtomicInteger rerunSignals = new AtomicInteger();
        final AtomicLong sink = new AtomicLong();
        private final ConcurrentHashMap<String, Integer> terminalPerTask = new ConcurrentHashMap<>();

        MeasuredProcessor(String taskType, int workRounds, int failOneIn, boolean alwaysFailHard) {
            this.taskType = taskType;
            this.workRounds = workRounds;
            this.failOneIn = failOneIn;
            this.alwaysFailHard = alwaysFailHard;
        }

        @Override
        public String taskType() {
            return taskType;
        }

        @Override
        public void onStart(TaskContext ctx) {
            starts.incrementAndGet();
            if (ctx.attemptCount() > 1 && ctx.retryCount() == 0) {
                rerunSignals.incrementAndGet();
            }
        }

        @Override
        public void process(TaskContext ctx) throws Exception {
            executions.incrementAndGet();
            String payload = String.valueOf(ctx.payload());
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < workRounds; i++) {
                bytes = digest.digest(bytes);
            }
            sink.addAndGet(bytes[0]);

            if (SLEEP_MILLIS > 0) {
                Thread.sleep(ThreadLocalRandom.current().nextLong(SLEEP_MILLIS));
            }

            if (alwaysFailHard) {
                throw new NonRetryableException("ALWAYS_FAILS", "this processor never succeeds");
            }
            if (failOneIn > 0 && ThreadLocalRandom.current().nextInt(failOneIn) == 0) {
                throw new IllegalStateException("transient failure under load");
            }
        }

        @Override
        public void onTerminal(TerminalContext ctx) {
            if (ctx.outcome() == TerminalOutcome.COMPLETED) {
                terminalCompleted.incrementAndGet();
            } else {
                terminalFailed.incrementAndGet();
            }
            if (terminalPerTask.merge(ctx.taskRef().taskId(), 1, Integer::sum) > 1) {
                doubleTerminal.incrementAndGet();
            }
        }
    }

    static final class CountingMetricsReporter implements MetricsReporter {
        final AtomicLong claimed = new AtomicLong();
        final AtomicLong completed = new AtomicLong();
        final AtomicLong retried = new AtomicLong();
        final AtomicLong failed = new AtomicLong();

        @Override
        public void taskClaimed(String taskType) {
            claimed.incrementAndGet();
        }

        @Override
        public void taskCompleted(String taskType, Duration duration) {
            completed.incrementAndGet();
        }

        @Override
        public void taskRetried(String taskType, String reasonCode) {
            retried.incrementAndGet();
        }

        @Override
        public void taskFailed(String taskType, String reasonCode) {
            failed.incrementAndGet();
        }
    }
}
