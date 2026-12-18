/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import com.palmyralabs.taskmesh.api.PayloadProvider;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.engine.TaskMeshEngine;
import com.palmyralabs.taskmesh.pressure.PoolLane;

@SpringBootTest(classes = { TestApplication.class, KneeSourceStepperTest.KneeBeans.class }, properties = {
        "spring.datasource.url=jdbc:h2:mem:kneesimple;DB_CLOSE_DELAY=-1", "taskmesh.query-interval-seconds=1",
        "taskmesh.worker-pool-size=24", "taskmesh.initial-pool-size=24", "taskmesh.pressure.reading-tracker=bounded",
        "taskmesh.pressure.detector=latency", "taskmesh.pressure.adjuster=stepper",
        "taskmesh.pressure.reading-history.block-seconds=1", "taskmesh.pressure.timer-rules.tick-seconds=1",
        "taskmesh.pressure.channels.1.band=30-60" })
class KneeSourceStepperTest {

    static final int KNEE_PERMITS = 4;
    static final int SERVICE_MILLIS = 20;
    static final int FETCHES_PER_TASK = 5;
    static final int TASKS = 4000;

    static final class KneeSource {
        private final Semaphore permits = new Semaphore(KNEE_PERMITS, true);

        int fetch() throws InterruptedException {
            long start = System.nanoTime();
            permits.acquire();
            try {
                Thread.sleep(SERVICE_MILLIS);
            } finally {
                permits.release();
            }
            return (int) ((System.nanoTime() - start) / 1_000_000);
        }
    }

    static final class KneeProcessor implements TaskProcessor {
        private final KneeSource source = new KneeSource();

        @Override
        public String taskType() {
            return "KNEE";
        }

        @Override
        public void process(TaskContext ctx) throws Exception {
            for (int i = 0; i < FETCHES_PER_TASK; i++) {
                ctx.pressure(1).feedback(source.fetch());
            }
        }
    }

    @TestConfiguration
    static class KneeBeans {

        @Bean
        KneeProcessor kneeProcessor() {
            return new KneeProcessor();
        }

        @Bean
        PayloadProviderFactory payloadProviderFactory() {
            PayloadProvider provider = TaskRef::taskId;
            return taskType -> provider;
        }
    }

    @Autowired
    private TaskMeshEngine engine;

    @Autowired
    private PoolLane lane;

    @Test
    void theStepperCutsToTheKneeAndGrowsBackToIt() throws InterruptedException {
        for (int i = 0; i < TASKS; i++) {
            engine.enqueue(new TaskRef("KNEE", "knee-" + i));
        }
        List<Integer> fromAbove = poolSizesFor(20);
        assertTrue(fromAbove.get(fromAbove.size() - 1) < 24, "the pool was cut from 24: " + fromAbove);
        assertTrue(lastFive(fromAbove).stream().allMatch(PoolSizes::nearTheKnee), "near the knee: " + fromAbove);
        engine.adjustPoolSize(2);
        List<Integer> fromBelow = poolSizesFor(20);
        assertTrue(fromBelow.get(fromBelow.size() - 1) > 2, "the pool grew from 2: " + fromBelow);
        assertTrue(lastFive(fromBelow).stream().allMatch(PoolSizes::nearTheKnee), "near the knee: " + fromBelow);
        assertEquals(24, lane.maxPool());
    }

    private List<Integer> poolSizesFor(int seconds) throws InterruptedException {
        List<Integer> sizes = new ArrayList<>();
        for (int second = 0; second < seconds; second++) {
            Thread.sleep(1000);
            sizes.add(engine.currentPoolSize());
        }
        return sizes;
    }

    private static List<Integer> lastFive(List<Integer> sizes) {
        return sizes.subList(sizes.size() - 5, sizes.size());
    }

    static final class PoolSizes {
        static boolean nearTheKnee(int size) {
            return size >= 4 && size <= 14;
        }
    }
}
