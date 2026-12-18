/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.it;

import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.engine.TaskMeshEngine;
import com.palmyralabs.taskmesh.simple.entity.TaskId;
import com.palmyralabs.taskmesh.simple.entity.TaskStatus;
import com.palmyralabs.taskmesh.simple.entity.TmTaskEntity;
import com.palmyralabs.taskmesh.simple.repository.TmIncidentRepository;
import com.palmyralabs.taskmesh.simple.repository.TmTaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@SpringBootTest(properties = { "spring.datasource.url=jdbc:h2:mem:scenariodb;DB_CLOSE_DELAY=-1" })
class ScenarioExplorationTest {

    @Autowired
    private TaskMeshEngine engine;
    @Autowired
    private TmTaskRepository taskRepository;
    @Autowired
    private TmIncidentRepository incidentRepository;
    @Autowired
    private TaskmeshTestApp.FlakyProcessor flaky;
    @Autowired
    private TaskmeshTestApp.CountingProcessor counting;

    @Test
    void flakyTaskRetriesTwiceThenCompletes() {
        TaskRef ref = new TaskRef("FLAKY", "flaky-1");
        engine.enqueue(ref);

        awaitStatus(ref, TaskStatus.COMPLETED, Duration.ofSeconds(30));
        assertTrue(flaky.attempts("flaky-1") >= 3, "at least 2 failures then a success");
        assertEquals(1, taskRow(ref).getAttemptCount(), "no operator rerun happened, so it stays attempt 1 (D33)");
        assertTrue(taskRow(ref).getRetryCount() >= 2, "at least the 2 retries recorded on the inner counter");
    }

    @Test
    void alwaysRetryableFailureExhaustsToFailedAndOpensIncident() {
        TaskRef ref = new TaskRef("RETRYFAIL", "exhaust-1");
        engine.enqueue(ref);

        awaitStatus(ref, TaskStatus.FAILED, Duration.ofSeconds(30));
        assertTrue(incidentRepository.findFirstByTaskTypeAndTaskIdAndResolvedAtIsNull("RETRYFAIL", "exhaust-1")
                .isPresent(), "retry-exhaustion must open an incident");
    }

    @Test
    void pausedEngineDoesNotProcessNewlyEnqueuedWork() {
        engine.pause("scenario-test");
        try {
            TaskRef ref = new TaskRef("OK", "paused-1");
            engine.enqueue(ref);

            sleep(Duration.ofSeconds(4));
            TmTaskEntity row = taskRepository.findById(new TaskId("OK", "paused-1")).orElseThrow();
            assertEquals(TaskStatus.QUEUED, row.getStatus(),
                    "a task enqueued while paused must not be processed until resume");
        } finally {
            engine.resume("scenario-test");
        }

        awaitStatus(new TaskRef("OK", "paused-1"), TaskStatus.COMPLETED, Duration.ofSeconds(15));
    }

    @Test
    void concurrentDuplicateEnqueueStaysConsistent() throws Exception {
        int threads = 25;
        TaskRef ref = new TaskRef("OK", "dup-1");
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    engine.enqueue(ref);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS), "enqueue threads finished");

        awaitStatus(ref, TaskStatus.COMPLETED, Duration.ofSeconds(15));
        assertTrue(counting.count("dup-1") >= 1, "processed at least once");
        assertEquals(TaskStatus.COMPLETED, taskRow(ref).getStatus(), "exactly one ledger row, ending COMPLETED");
    }

    @Test
    void highVolumeAllComplete() {
        int n = 500;
        for (int i = 0; i < n; i++) {
            engine.enqueue(new TaskRef("OK", "vol-" + i));
        }
        await(() -> taskRepository.findByTaskTypeAndStatus("OK", TaskStatus.COMPLETED).stream()
                .filter(t -> t.getTaskId().startsWith("vol-")).count() == n, Duration.ofSeconds(60));
    }

    private TmTaskEntity taskRow(TaskRef ref) {
        return taskRepository.findById(new TaskId(ref.taskType(), ref.taskId())).orElseThrow();
    }

    private void awaitStatus(TaskRef ref, TaskStatus expected, Duration timeout) {
        await(() -> {
            TmTaskEntity row = taskRepository.findById(new TaskId(ref.taskType(), ref.taskId())).orElse(null);
            return row != null && row.getStatus() == expected;
        }, timeout);
    }

    private void await(BooleanSupplier condition, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            sleep(Duration.ofMillis(100));
        }
        fail("condition not met within " + timeout);
    }

    private void sleep(Duration d) {
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
