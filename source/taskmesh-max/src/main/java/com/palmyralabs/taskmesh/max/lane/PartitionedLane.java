/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.engine.ExecutionLane;
import com.palmyralabs.taskmesh.max.PartitionedTaskLedger;
import com.palmyralabs.taskmesh.pressure.CountListener;
import com.palmyralabs.taskmesh.pressure.SteeredLane;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionLaneView;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.PRESSURE)
public final class PartitionedLane implements ExecutionLane, SteeredLane, PartitionLaneView {

    public static final int INITIAL_ALLOTMENT = 4;
    public static final double COLD_TASK_SECONDS = 3.0;

    private final PartitionedExecutionQueue queue;
    private final PartitionedPoller poller;
    private final PartitionedPoller.ClaimableSource source;
    private final int maxPool;
    private final String nodeId;
    private volatile IntSupplier currentPool;
    private volatile IntConsumer resizePool;
    private volatile int ceiling = Integer.MAX_VALUE;

    public PartitionedLane(PartitionedTaskLedger ledger, int depth, int maxPool, long pollMinMillis, long pollMaxMillis,
            int minAllotment, int initialAllotment, String nodeId) {
        this(new PartitionedPoller.ClaimableSource() {
            @Override
            public List<TaskRef> inPartition(Instant now, String partitionKey, int limit) {
                return ledger.pullPendingInPartition(now, partitionKey, limit);
            }

            @Override
            public List<TaskRef> excluding(Instant now, Collection<String> partitionKeys, int limit) {
                return ledger.pullPendingExcludingPartitions(now, partitionKeys, limit);
            }

            @Override
            public boolean isHeld(TaskRef taskRef) {
                return ledger.isHeld(taskRef);
            }
        }, depth, maxPool, pollMinMillis, pollMaxMillis, minAllotment, initialAllotment, nodeId);
    }

    PartitionedLane(PartitionedPoller.ClaimableSource source, int depth, int maxPool, long pollMinMillis,
            long pollMaxMillis, int minAllotment, String nodeId) {
        this(source, depth, maxPool, pollMinMillis, pollMaxMillis, minAllotment, INITIAL_ALLOTMENT, nodeId);
    }

    PartitionedLane(PartitionedPoller.ClaimableSource source, int depth, int maxPool, long pollMinMillis,
            long pollMaxMillis, int minAllotment, int initialAllotment, String nodeId) {
        this.maxPool = Math.max(1, maxPool);
        this.nodeId = nodeId;
        this.source = source;
        this.queue = new PartitionedExecutionQueue(depth, initialAllotment, this.maxPool, minAllotment);
        this.poller = new PartitionedPoller(queue, source, COLD_TASK_SECONDS, 2.0 * pollMaxMillis / 1000.0,
                pollMinMillis, pollMaxMillis, nodeId);
    }

    public void bindPool(IntSupplier currentPoolSize, IntConsumer adjustPoolSize) {
        this.currentPool = currentPoolSize;
        this.resizePool = adjustPoolSize;
    }

    @Override
    public BlockingQueue<Runnable> workQueue() {
        return queue;
    }

    @Override
    public boolean offer(TaskRef taskRef, Runnable dispatch) {
        return queue.offer(new PartitionedTask(taskRef, dispatch));
    }

    @Override
    public boolean acceptsDirectPush() {
        return !queue.isHalfFull();
    }

    @Override
    public long poll(Instant now, Predicate<TaskRef> submit) {
        return poll(now, submit, dropped -> {
        });
    }

    @Override
    public long poll(Instant now, Predicate<TaskRef> submit, Consumer<TaskRef> dropped) {
        List<PartitionedTask> held = queue.removeQueuedIf(source::isHeld);
        if (!held.isEmpty()) {
            held.forEach(task -> dropped.accept(task.taskRef()));
            log.info("dropped {} queued tasks of held partitions on node {}", held.size(), nodeId);
        }
        return poller.poll(now, System.nanoTime(), submit);
    }

    @Override
    public void clear(Consumer<TaskRef> dropped) {
        queue.clearQueued().forEach(task -> dropped.accept(task.taskRef()));
    }

    @Override
    public int allotment(String partitionKey) {
        return queue.allotment(partitionKey);
    }

    @Override
    public int active(String partitionKey) {
        return queue.active(partitionKey);
    }

    @Override
    public int activeTotal() {
        return queue.activeTotal();
    }

    @Override
    public int currentPool() {
        IntSupplier current = currentPool;
        return current != null ? current.getAsInt() : 0;
    }

    @Override
    public int maxPool() {
        return maxPool;
    }

    @Override
    public int minAllotment() {
        return queue.minAllotment();
    }

    @Override
    public void stepAllotment(String partitionKey, int step) {
        queue.stepOne(partitionKey, step, Math.min(maxPool, ceiling));
    }

    @Override
    public boolean saturated(String partitionKey) {
        return queue.saturated(partitionKey);
    }

    @Override
    public void setCeiling(int ceiling) {
        this.ceiling = ceiling;
        if (ceiling < currentPool()) {
            cycle();
        }
    }

    @Override
    public boolean forget(String partitionKey) {
        if (!queue.forget(partitionKey)) {
            return false;
        }
        poller.forget(partitionKey);
        return true;
    }

    @Override
    public void countRunningWith(Function<String, CountListener> listeners) {
        queue.countRunningWith(listeners);
    }

    public void setCycleSeconds(long seconds) {
        queue.setLiveCycles((int) Math.max(1, (30 + Math.max(1, seconds) - 1) / Math.max(1, seconds)));
    }

    @Override
    public synchronized void cycle() {
        IntConsumer resize = resizePool;
        int before = currentPool();
        int c = ceiling;
        int next = queue.applyCycle(Map.of(), c, before, maxPool);
        if (resize != null && next != before) {
            resize.accept(next);
            log.debug("partitioned pool {} -> {} on node {} (ceiling {})", before, next, nodeId,
                    c == Integer.MAX_VALUE ? "none" : c);
        }
    }

    public List<PartitionSnapshot> snapshot() {
        return queue.snapshot();
    }

    public int parkedCount() {
        return queue.parkedCount();
    }
}
