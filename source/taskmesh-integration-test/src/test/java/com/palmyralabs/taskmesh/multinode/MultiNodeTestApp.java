/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.multinode;

import com.palmyralabs.taskmesh.api.PayloadProvider;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.simple.starter.TaskmeshEngineAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootApplication(exclude = { HibernateJpaAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class, TaskmeshEngineAutoConfiguration.class })
public class MultiNodeTestApp {

    public static class NodeTrackingProcessor implements TaskProcessor {
        private final ConcurrentMap<String, Set<String>> nodesByTask = new ConcurrentHashMap<>();
        private final ConcurrentMap<String, AtomicInteger> runsByNode = new ConcurrentHashMap<>();

        @Override
        public String taskType() {
            return "MN";
        }

        @Override
        public void process(TaskContext ctx) throws InterruptedException {
            String node = nodeOf(Thread.currentThread().getName());
            nodesByTask.computeIfAbsent(ctx.taskRef().taskId(), k -> ConcurrentHashMap.newKeySet()).add(node);
            runsByNode.computeIfAbsent(node, k -> new AtomicInteger()).incrementAndGet();
            Thread.sleep(50);
        }

        static String nodeOf(String threadName) {
            int worker = threadName.lastIndexOf("-worker-");
            if (threadName.startsWith("taskmesh-") && worker > 0) {
                return threadName.substring("taskmesh-".length(), worker);
            }
            return threadName;
        }

        public int runsBy(String node) {
            AtomicInteger c = runsByNode.get(node);
            return c == null ? 0 : c.get();
        }

        public int totalRuns() {
            return runsByNode.values().stream().mapToInt(AtomicInteger::get).sum();
        }

        public long tasksRunByMultipleNodes() {
            return nodesByTask.values().stream().filter(s -> s.size() > 1).count();
        }
    }

    public static class StallOnNode1Processor implements TaskProcessor {
        private final ConcurrentMap<String, AtomicInteger> runsByNode = new ConcurrentHashMap<>();

        @Override
        public String taskType() {
            return "STALL";
        }

        @Override
        public void process(TaskContext ctx) throws InterruptedException {
            String node = NodeTrackingProcessor.nodeOf(Thread.currentThread().getName());
            runsByNode.computeIfAbsent(node, k -> new AtomicInteger()).incrementAndGet();
            Thread.sleep(node.equals("node-1") ? 8000L : 50L);
        }

        public int runsBy(String node) {
            AtomicInteger c = runsByNode.get(node);
            return c == null ? 0 : c.get();
        }
    }

    @Bean
    public NodeTrackingProcessor nodeTrackingProcessor() {
        return new NodeTrackingProcessor();
    }

    @Bean
    public StallOnNode1Processor stallProcessor() {
        return new StallOnNode1Processor();
    }

    public static class RandomDelayProcessor implements TaskProcessor {
        private final ConcurrentMap<String, AtomicInteger> runsByNode = new ConcurrentHashMap<>();

        @Override
        public String taskType() {
            return "RND";
        }

        @Override
        public void process(TaskContext ctx) throws InterruptedException {
            Thread.sleep(2000L + java.util.concurrent.ThreadLocalRandom.current().nextLong(3001L));
            String node = NodeTrackingProcessor.nodeOf(Thread.currentThread().getName());
            runsByNode.computeIfAbsent(node, k -> new AtomicInteger()).incrementAndGet();
        }

        public int runsBy(String node) {
            AtomicInteger c = runsByNode.get(node);
            return c == null ? 0 : c.get();
        }

        public int totalRuns() {
            return runsByNode.values().stream().mapToInt(AtomicInteger::get).sum();
        }
    }

    @Bean
    public RandomDelayProcessor randomDelayProcessor() {
        return new RandomDelayProcessor();
    }

    @Bean
    public PayloadProviderFactory payloadProviderFactory() {
        PayloadProvider provider = ref -> ref.taskId();
        return taskType -> provider;
    }
}
