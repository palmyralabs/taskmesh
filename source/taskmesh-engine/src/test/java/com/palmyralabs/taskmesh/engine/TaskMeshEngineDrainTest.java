/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.engine.impl.SchedulingConfig;
import com.palmyralabs.taskmesh.exception.TaskInterruptedException;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskMeshEngineDrainTest {

    record NoPayload() {
    }

    private static final String TYPE = "DRAIN";

    private record Node(TaskMeshEngine engine, InMemoryMetricsReporter metrics, InMemoryPayloadStore payloads) {
    }

    private static Node node(String id, InMemoryTaskStore store, InMemoryPayloadStore payloads,
            FixedDelayRetryPolicy retry, TaskProcessor processor) {
        NodeInfoProvider nodeInfo = () -> id;
        InMemoryClaimStrategy claims = new InMemoryClaimStrategy(store, nodeInfo, retry);
        InMemoryMetricsReporter metrics = new InMemoryMetricsReporter();
        TaskMeshEngine engine = TaskMeshEngine.builder().nodeInfoProvider(nodeInfo).processors(List.of(processor))
                .claimStrategy(claims).heartbeatStrategy(new InMemoryHeartbeatStrategy(claims))
                .taskLedger(new InMemoryTaskLedger(store)).backlogPromoter(new InMemoryBacklogPromoter())
                .pauseController(new InMemoryPauseController()).historyWriter(new InMemoryHistoryWriter())
                .auditEventSink(new InMemoryAuditEventSink()).incidentStore(new InMemoryIncidentStore())
                .metricsReporter(metrics).payloadProviderFactory(new SingleProviderPayloadProviderFactory(payloads))
                .schedulingConfig(SchedulingConfig.builder().queryIntervalSeconds(1).workerPoolSize(4)
                        .shutdownWaitSeconds(5).build())
                .build();
        return new Node(engine, metrics, payloads);
    }

    private static TaskProcessor processor(java.util.function.Consumer<TaskContext> body) {
        return new TaskProcessor() {
            @Override
            public String taskType() {
                return TYPE;
            }

            @Override
            public void process(TaskContext ctx) {
                body.accept(ctx);
            }
        };
    }

    @Test
    void d4RetryTailCompletesAfterTheRestDrained() throws Exception {
        AtomicBoolean down = new AtomicBoolean(true);
        Map<String, Long> doneAt = new ConcurrentHashMap<>();
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryPayloadStore payloads = new InMemoryPayloadStore();
        Node n = node("node-1", store, payloads, new FixedDelayRetryPolicy(20, Duration.ofMillis(200)),
                processor(ctx -> {
                    if (ctx.taskRef().taskId().startsWith("X") && down.get()) {
                        throw new IllegalStateException("source down");
                    }
                    doneAt.put(ctx.taskRef().taskId(), System.nanoTime());
                }));
        n.engine().start();
        try {
            for (int i = 0; i < 20; i++) {
                for (String p : new String[] { "X", "OK" }) {
                    TaskRef t = new TaskRef(TYPE, p + "-" + i, p);
                    payloads.store(t, new NoPayload());
                    n.engine().enqueue(t);
                }
            }
            waitUntil(() -> doneAt.keySet().stream().filter(k -> k.startsWith("OK")).count() == 20);
            long othersDone = System.nanoTime();
            down.set(false);
            waitUntil(() -> doneAt.size() == 40);
            assertTrue(doneAt.entrySet().stream().filter(e -> e.getKey().startsWith("X"))
                    .allMatch(e -> e.getValue() > othersDone), "the tail ran after the rest drained");
            assertTrue(n.metrics().failures().isEmpty(), "no task ran out of retries");
            System.out.println("[D4-engine] retries=" + n.metrics().retries().size());
        } finally {
            n.engine().stop();
        }
    }

    @Test
    void d6TwoEnginesDrainWhileOneStopsGracefully() throws Exception {
        Map<String, AtomicInteger> completions = new ConcurrentHashMap<>();
        InMemoryTaskStore store = new InMemoryTaskStore();
        InMemoryPayloadStore payloads = new InMemoryPayloadStore();
        FixedDelayRetryPolicy retry = new FixedDelayRetryPolicy(10, Duration.ofMillis(100));
        TaskProcessor work = processor(ctx -> {
            for (int step = 0; step < 10; step++) {
                if (ctx.isShutdownRequested()) {
                    throw new TaskInterruptedException("Node shutting down", true);
                }
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            completions.computeIfAbsent(ctx.taskRef().taskId(), k -> new AtomicInteger()).incrementAndGet();
        });
        Node a = node("node-a", store, payloads, retry, work);
        Node b = node("node-b", store, payloads, retry, work);
        a.engine().start();
        b.engine().start();
        try {
            for (int i = 0; i < 60; i++) {
                TaskRef t = new TaskRef(TYPE, "T-" + i, i % 2 == 0 ? "P1" : "P2");
                payloads.store(t, new NoPayload());
                a.engine().enqueue(t);
            }
            waitUntil(() -> completions.size() >= 15);
            a.engine().stop();
            waitUntil(() -> completions.size() == 60);
            assertTrue(completions.values().stream().allMatch(c -> c.get() == 1), "each task completed once");
            assertTrue(a.metrics().retries().isEmpty() && b.metrics().retries().isEmpty(), "no retry charged");
            System.out.println("[D6-engine] yieldedByA=" + a.metrics().yields().size() + " completedA="
                    + a.metrics().completions().size() + " completedB=" + b.metrics().completions().size());
        } finally {
            b.engine().stop();
        }
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met within 30 s");
            }
            Thread.sleep(20);
        }
    }
}
