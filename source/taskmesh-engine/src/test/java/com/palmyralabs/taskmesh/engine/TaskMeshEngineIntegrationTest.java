/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.HistoryEventType;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TypedTaskProcessor;
import com.palmyralabs.taskmesh.engine.impl.SchedulingConfig;
import com.palmyralabs.taskmesh.testkit.FixedDelayRetryPolicy;
import com.palmyralabs.taskmesh.testkit.InMemoryAuditEventSink;
import com.palmyralabs.taskmesh.testkit.InMemoryBacklogPromoter;
import com.palmyralabs.taskmesh.testkit.InMemoryClaimStrategy;
import com.palmyralabs.taskmesh.testkit.InMemoryHeartbeatStrategy;
import com.palmyralabs.taskmesh.testkit.InMemoryHistoryWriter;
import com.palmyralabs.taskmesh.testkit.InMemoryIncidentStore;
import com.palmyralabs.taskmesh.testkit.InMemoryMetricsReporter;
import com.palmyralabs.taskmesh.testkit.InMemoryPauseController;
import com.palmyralabs.taskmesh.testkit.InMemoryPayloadStore;
import com.palmyralabs.taskmesh.testkit.InMemoryTaskLedger;
import com.palmyralabs.taskmesh.testkit.InMemoryTaskStore;
import com.palmyralabs.taskmesh.testkit.SingleProviderPayloadProviderFactory;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskMeshEngineIntegrationTest {

    record GreetingPayload(String name) {
    }

    @Test
    void completesASimpleTaskEndToEnd() throws Exception {
        NodeInfoProvider nodeInfoProvider = () -> "node-1";
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryClaimStrategy claimStrategy = new InMemoryClaimStrategy(store, nodeInfoProvider,
                new FixedDelayRetryPolicy(3, Duration.ofMillis(10)));
        InMemoryHeartbeatStrategy heartbeatStrategy = new InMemoryHeartbeatStrategy(claimStrategy);
        InMemoryTaskLedger taskLedger = new InMemoryTaskLedger(store);
        InMemoryHistoryWriter historyWriter = new InMemoryHistoryWriter();
        InMemoryAuditEventSink auditEventSink = new InMemoryAuditEventSink();
        InMemoryIncidentStore incidentStore = new InMemoryIncidentStore();
        InMemoryMetricsReporter metricsReporter = new InMemoryMetricsReporter();
        InMemoryPauseController pauseController = new InMemoryPauseController();
        InMemoryPayloadStore payloadStore = new InMemoryPayloadStore();

        CountDownLatch completed = new CountDownLatch(1);

        TaskProcessor processor = new TypedTaskProcessor<GreetingPayload>() {
            @Override
            public String taskType() {
                return "GREETING";
            }

            @Override
            protected Class<GreetingPayload> payloadType() {
                return GreetingPayload.class;
            }

            @Override
            protected void process(TaskContext ctx, GreetingPayload payload) {
                ctx.checkpoint();
                completed.countDown();
            }
        };

        TaskMeshEngine engine = TaskMeshEngine.builder().nodeInfoProvider(nodeInfoProvider)
                .processors(List.of(processor)).claimStrategy(claimStrategy).heartbeatStrategy(heartbeatStrategy)
                .taskLedger(taskLedger).backlogPromoter(new InMemoryBacklogPromoter()).pauseController(pauseController)
                .historyWriter(historyWriter).auditEventSink(auditEventSink).incidentStore(incidentStore)
                .metricsReporter(metricsReporter)
                .payloadProviderFactory(new SingleProviderPayloadProviderFactory(payloadStore))
                .schedulingConfig(SchedulingConfig.builder().queryIntervalSeconds(1).build()).build();

        TaskRef taskRef = new TaskRef("GREETING", "t1");
        payloadStore.store(taskRef, new GreetingPayload("Ada"));

        engine.start();
        try {
            engine.enqueue(taskRef);
            assertTrue(completed.await(5, TimeUnit.SECONDS));
            waitUntil(() -> historyWriter.events().stream().anyMatch(e -> e.type() == HistoryEventType.COMPLETED));
        } finally {
            engine.stop();
        }

        assertEquals(1, metricsReporter.completions().size());
        assertTrue(incidentStore.openIncidents().isEmpty());
        assertTrue(historyWriter.events().stream().anyMatch(e -> e.type() == HistoryEventType.STARTED));
    }

    @Test
    void exhaustsRetriesAndOpensIncident() throws Exception {
        NodeInfoProvider nodeInfoProvider = () -> "node-1";
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryClaimStrategy claimStrategy = new InMemoryClaimStrategy(store, nodeInfoProvider,
                new FixedDelayRetryPolicy(2, Duration.ZERO));
        InMemoryHeartbeatStrategy heartbeatStrategy = new InMemoryHeartbeatStrategy(claimStrategy);
        InMemoryTaskLedger taskLedger = new InMemoryTaskLedger(store);
        InMemoryHistoryWriter historyWriter = new InMemoryHistoryWriter();
        InMemoryAuditEventSink auditEventSink = new InMemoryAuditEventSink();
        InMemoryIncidentStore incidentStore = new InMemoryIncidentStore();
        InMemoryMetricsReporter metricsReporter = new InMemoryMetricsReporter();
        InMemoryPauseController pauseController = new InMemoryPauseController();
        InMemoryPayloadStore payloadStore = new InMemoryPayloadStore();

        AtomicInteger attempts = new AtomicInteger();

        TaskProcessor processor = new TaskProcessor() {
            @Override
            public String taskType() {
                return "FAIL";
            }

            @Override
            public void process(TaskContext ctx) {
                attempts.incrementAndGet();
                throw new RuntimeException("boom");
            }
        };

        TaskMeshEngine engine = TaskMeshEngine.builder().nodeInfoProvider(nodeInfoProvider)
                .processors(List.of(processor)).claimStrategy(claimStrategy).heartbeatStrategy(heartbeatStrategy)
                .taskLedger(taskLedger).backlogPromoter(new InMemoryBacklogPromoter()).pauseController(pauseController)
                .historyWriter(historyWriter).auditEventSink(auditEventSink).incidentStore(incidentStore)
                .metricsReporter(metricsReporter)
                .payloadProviderFactory(new SingleProviderPayloadProviderFactory(payloadStore))
                .schedulingConfig(SchedulingConfig.builder().queryIntervalSeconds(1).build()).build();

        TaskRef taskRef = new TaskRef("FAIL", "t1");
        payloadStore.store(taskRef, new GreetingPayload("x"));

        engine.start();
        try {
            engine.enqueue(taskRef);
            waitUntil(() -> !incidentStore.openIncidents().isEmpty());
        } finally {
            engine.stop();
        }

        assertTrue(attempts.get() >= 3, "expected 3 attempts before exhaustion, got " + attempts.get());
        assertFalse(incidentStore.openIncidents().isEmpty());
        assertFalse(metricsReporter.failures().isEmpty());
        assertTrue(metricsReporter.retries().size() >= 2);
    }

    @Test
    void adjustPoolSizeResizesWithinBuiltCeilingAndIgnoresOutOfRangeRequests() throws Exception {
        NodeInfoProvider nodeInfoProvider = () -> "node-1";
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryClaimStrategy claimStrategy = new InMemoryClaimStrategy(store, nodeInfoProvider,
                new FixedDelayRetryPolicy(3, Duration.ofMillis(10)));
        InMemoryHeartbeatStrategy heartbeatStrategy = new InMemoryHeartbeatStrategy(claimStrategy);
        InMemoryTaskLedger taskLedger = new InMemoryTaskLedger(store);

        TaskProcessor processor = new TaskProcessor() {
            @Override
            public String taskType() {
                return "NOOP";
            }

            @Override
            public void process(TaskContext ctx) {
            }
        };

        TaskMeshEngine engine = TaskMeshEngine.builder().nodeInfoProvider(nodeInfoProvider)
                .processors(List.of(processor)).claimStrategy(claimStrategy).heartbeatStrategy(heartbeatStrategy)
                .taskLedger(taskLedger).backlogPromoter(new InMemoryBacklogPromoter())
                .pauseController(new InMemoryPauseController()).historyWriter(new InMemoryHistoryWriter())
                .auditEventSink(new InMemoryAuditEventSink()).incidentStore(new InMemoryIncidentStore())
                .metricsReporter(new InMemoryMetricsReporter())
                .payloadProviderFactory(new SingleProviderPayloadProviderFactory(new InMemoryPayloadStore()))
                .schedulingConfig(SchedulingConfig.builder().workerPoolSize(8).queryIntervalSeconds(1).build()).build();

        assertEquals(8, engine.currentPoolSize());

        engine.adjustPoolSize(3);
        assertEquals(3, engine.currentPoolSize());

        engine.adjustPoolSize(6);
        assertEquals(6, engine.currentPoolSize());
        assertEquals(6, liveWorkers("taskmesh-node-1-worker-", 6), "live worker threads after growing 3 -> 6");

        engine.adjustPoolSize(100);
        assertEquals(8, engine.currentPoolSize());

        engine.adjustPoolSize(0);
        assertEquals(1, engine.currentPoolSize());
    }

    private static int liveWorkers(String prefix, int expected) throws InterruptedException {
        long until = System.currentTimeMillis() + 3000;
        int n;
        do {
            n = (int) Thread.getAllStackTraces().keySet().stream()
                    .filter(t -> t.isAlive() && t.getName().startsWith(prefix)).count();
            if (n == expected) {
                return n;
            }
            Thread.sleep(50);
        } while (System.currentTimeMillis() < until);
        return n;
    }

    @Test
    void queuedAndActiveTaskCountsReflectInMemoryLoad() throws Exception {
        NodeInfoProvider nodeInfoProvider = () -> "node-1";
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryClaimStrategy claimStrategy = new InMemoryClaimStrategy(store, nodeInfoProvider,
                new FixedDelayRetryPolicy(3, Duration.ofMillis(10)));
        InMemoryPayloadStore payloadStore = new InMemoryPayloadStore();
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger finished = new AtomicInteger();

        TaskProcessor processor = new TaskProcessor() {
            @Override
            public String taskType() {
                return "BLOCK";
            }

            @Override
            public void process(TaskContext ctx) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                finished.incrementAndGet();
            }
        };

        TaskMeshEngine engine = TaskMeshEngine.builder().nodeInfoProvider(nodeInfoProvider)
                .processors(List.of(processor)).claimStrategy(claimStrategy)
                .heartbeatStrategy(new InMemoryHeartbeatStrategy(claimStrategy))
                .taskLedger(new InMemoryTaskLedger(store)).backlogPromoter(new InMemoryBacklogPromoter())
                .pauseController(new InMemoryPauseController()).historyWriter(new InMemoryHistoryWriter())
                .auditEventSink(new InMemoryAuditEventSink()).incidentStore(new InMemoryIncidentStore())
                .metricsReporter(new InMemoryMetricsReporter())
                .payloadProviderFactory(new SingleProviderPayloadProviderFactory(payloadStore))
                .schedulingConfig(SchedulingConfig.builder().workerPoolSize(1).queryIntervalSeconds(1).build()).build();

        engine.start();
        try {
            waitUntil(() -> engine.activeTaskCount() == 0 && engine.queuedTaskCount() == 0);

            for (int i = 1; i <= 3; i++) {
                TaskRef ref = new TaskRef("BLOCK", "t" + i);
                payloadStore.store(ref, new GreetingPayload("x"));
                engine.enqueue(ref);
            }
            waitUntil(() -> engine.activeTaskCount() == 1 && engine.queuedTaskCount() == 2);

            release.countDown();
            waitUntil(() -> finished.get() == 3);
            waitUntil(() -> engine.activeTaskCount() == 0 && engine.queuedTaskCount() == 0);
        } finally {
            release.countDown();
            engine.stop();
        }
    }

    @Test
    void aPausedClusterPromotesNoBacklog() throws Exception {
        CountingBacklogPromoter promoter = new CountingBacklogPromoter();
        InMemoryPauseController pauseController = new InMemoryPauseController();
        pauseController.requestPause();

        TaskMeshEngine engine = engineWithPromoter(promoter, pauseController);
        engine.start();
        try {
            Thread.sleep(2_500);
            assertEquals(0, promoter.calls.get(),
                    "a paused cluster must not promote — promotion is upstream of the claim the pause is meant to stop");

            pauseController.resume();
            waitUntil(() -> promoter.calls.get() > 0);
        } finally {
            engine.stop();
        }
        assertTrue(promoter.calls.get() > 0, "and promotion must resume once the pause is lifted");
    }

    private static TaskMeshEngine engineWithPromoter(CountingBacklogPromoter promoter,
            InMemoryPauseController pauseController) {
        NodeInfoProvider nodeInfoProvider = () -> "node-1";
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryClaimStrategy claimStrategy = new InMemoryClaimStrategy(store, nodeInfoProvider,
                new FixedDelayRetryPolicy(3, Duration.ofMillis(10)));
        TaskProcessor processor = new TaskProcessor() {
            @Override
            public String taskType() {
                return "PROMOTE";
            }

            @Override
            public void process(TaskContext ctx) {
            }
        };
        return TaskMeshEngine.builder().nodeInfoProvider(nodeInfoProvider).processors(List.of(processor))
                .claimStrategy(claimStrategy).heartbeatStrategy(new InMemoryHeartbeatStrategy(claimStrategy))
                .taskLedger(new InMemoryTaskLedger(store)).backlogPromoter(promoter).pauseController(pauseController)
                .historyWriter(new InMemoryHistoryWriter()).auditEventSink(new InMemoryAuditEventSink())
                .incidentStore(new InMemoryIncidentStore()).metricsReporter(new InMemoryMetricsReporter())
                .payloadProviderFactory(new SingleProviderPayloadProviderFactory(new InMemoryPayloadStore()))
                .schedulingConfig(SchedulingConfig.builder().queryIntervalSeconds(1).backlogIntervalSeconds(1).build())
                .build();
    }

    static final class CountingBacklogPromoter implements BacklogPromoter {
        final AtomicInteger calls = new AtomicInteger();
        volatile int throwOnCall;

        @Override
        public void onEnqueue(TaskRef taskRef, String nodeId) {
        }

        @Override
        public int promote(String taskType, java.time.Instant now, int limit) {
            int call = calls.incrementAndGet();
            if (call == throwOnCall) {
                throw new IllegalStateException("simulated promotion failure on call " + call);
            }
            return 0;
        }
    }

    @Test
    void aThrowingPromoterDoesNotRetireThePromotionSchedule() throws Exception {
        CountingBacklogPromoter promoter = new CountingBacklogPromoter();
        promoter.throwOnCall = 1;

        TaskMeshEngine engine = engineWithPromoter(promoter, new InMemoryPauseController());
        engine.start();
        try {
            waitUntil(() -> promoter.calls.get() >= 4);
        } finally {
            engine.stop();
        }
        assertTrue(promoter.calls.get() >= 4,
                "promotion must keep running after a failed cycle, not be silently suppressed — got only "
                        + promoter.calls.get() + " call(s)");
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) {
            Thread.sleep(50);
        }
        assertTrue(condition.getAsBoolean(), "condition not met within timeout");
    }
}
