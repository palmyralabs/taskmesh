/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import java.util.AbstractQueue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Predicate;

import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.pressure.CountListener;
import com.palmyralabs.taskmesh.spi.max.lane.PartitionSnapshot;

final class PartitionedExecutionQueue extends AbstractQueue<Runnable> implements BlockingQueue<Runnable> {

    static final int MIN_ALLOTMENT = 2;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition available = lock.newCondition();
    private final Condition notFull = lock.newCondition();
    private final ThreadLocal<Partition> lastPartitionServedByThisWorker = new ThreadLocal<>();
    private final Map<String, Partition> partitions = new LinkedHashMap<>();
    private final NextPartitionChooser chooser = new NextPartitionChooser(partitions.values());
    private final AllotmentPlanner planner;
    private final int depth;
    private final int minAllotment;
    private final int initialAllotment;
    private int totalQueued;
    private int parked;
    private volatile Function<String, CountListener> runningListeners = key -> CountListener.NONE;

    PartitionedExecutionQueue(int depth, int initialAllotment, int maxAllotment) {
        this(depth, initialAllotment, maxAllotment, Math.min(MIN_ALLOTMENT, initialAllotment));
    }

    PartitionedExecutionQueue(int depth, int initialAllotment, int maxAllotment, int minAllotment) {
        if (depth < 1) {
            throw new IllegalArgumentException("depth must be positive, was " + depth);
        }
        this.depth = depth;
        int largest = Math.max(1, maxAllotment);
        this.minAllotment = Math.max(1, Math.min(minAllotment, largest));
        this.initialAllotment = Math.max(this.minAllotment, Math.min(initialAllotment, largest));
        this.planner = new AllotmentPlanner(partitions.values(), this.minAllotment, largest);
    }

    void countRunningWith(Function<String, CountListener> listeners) {
        runningListeners = listeners == null ? key -> CountListener.NONE : listeners;
    }

    @Override
    public boolean offer(Runnable runnable) {
        PartitionedTask task = asTask(runnable);
        lock.lock();
        try {
            return enqueueLocked(task);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean offer(Runnable runnable, long timeout, TimeUnit unit) throws InterruptedException {
        PartitionedTask task = asTask(runnable);
        long nanos = unit.toNanos(timeout);
        lock.lockInterruptibly();
        try {
            while (!enqueueLocked(task)) {
                if (nanos <= 0) {
                    return false;
                }
                nanos = notFull.awaitNanos(nanos);
            }
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void put(Runnable runnable) throws InterruptedException {
        PartitionedTask task = asTask(runnable);
        lock.lockInterruptibly();
        try {
            while (!enqueueLocked(task)) {
                notFull.await();
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Runnable take() throws InterruptedException {
        lock.lockInterruptibly();
        try {
            while (true) {
                Runnable task = takeLocked();
                if (task != null) {
                    return task;
                }
                parked++;
                try {
                    available.await();
                } finally {
                    parked--;
                }
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Runnable poll(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        lock.lockInterruptibly();
        try {
            while (true) {
                Runnable task = takeLocked();
                if (task != null) {
                    return task;
                }
                if (nanos <= 0) {
                    return null;
                }
                parked++;
                try {
                    nanos = available.awaitNanos(nanos);
                } finally {
                    parked--;
                }
            }
        } finally {
            lock.unlock();
        }
    }

    int applyCycle(Map<String, Integer> steps, int poolCeiling, int currentPool, int maxPool) {
        lock.lock();
        try {
            int next = planner.applyCycle(steps, poolCeiling, currentPool, maxPool);
            available.signalAll();
            return next;
        } finally {
            lock.unlock();
        }
    }

    int stepOne(String key, int step, int cap) {
        lock.lock();
        try {
            int allotment = planner.stepOne(partitionLocked(key), step, cap);
            available.signalAll();
            return allotment;
        } finally {
            lock.unlock();
        }
    }

    boolean forget(String key) {
        lock.lock();
        try {
            Partition partition = partitions.get(key);
            if (partition == null || partition.hasWork() || partition.active > 0) {
                return false;
            }
            partitions.remove(key);
            return true;
        } finally {
            lock.unlock();
        }
    }

    void setLiveCycles(int cycles) {
        planner.setLiveCycles(cycles);
    }

    boolean saturated(String key) {
        lock.lock();
        try {
            Partition partition = partitions.get(key);
            return partition != null && partition.saturated;
        } finally {
            lock.unlock();
        }
    }

    int allotment(String key) {
        lock.lock();
        try {
            Partition partition = partitions.get(key);
            return partition == null ? initialAllotment : partition.allotment;
        } finally {
            lock.unlock();
        }
    }

    int active(String key) {
        lock.lock();
        try {
            Partition partition = partitions.get(key);
            return partition == null ? 0 : partition.active;
        } finally {
            lock.unlock();
        }
    }

    int activeTotal() {
        lock.lock();
        try {
            int total = 0;
            for (Partition partition : partitions.values()) {
                total += partition.active;
            }
            return total;
        } finally {
            lock.unlock();
        }
    }

    int minAllotment() {
        return minAllotment;
    }

    int initialAllotment() {
        return initialAllotment;
    }

    int depth() {
        return depth;
    }

    List<PartitionSnapshot> snapshot() {
        lock.lock();
        try {
            int liveCycles = planner.liveCycles();
            List<PartitionSnapshot> out = new ArrayList<>(partitions.size());
            partitions.values().forEach(partition -> out.add(partition.snapshot(liveCycles)));
            return out;
        } finally {
            lock.unlock();
        }
    }

    int parkedCount() {
        lock.lock();
        try {
            return parked;
        } finally {
            lock.unlock();
        }
    }

    boolean isHalfFull() {
        lock.lock();
        try {
            return totalQueued > (depth >> 1);
        } finally {
            lock.unlock();
        }
    }

    List<PartitionedTask> clearQueued() {
        List<PartitionedTask> out = new ArrayList<>();
        lock.lock();
        try {
            for (Partition partition : partitions.values()) {
                out.addAll(partition.queue);
                partition.queue.clear();
            }
            totalQueued = 0;
            notFull.signalAll();
            return out;
        } finally {
            lock.unlock();
        }
    }

    List<PartitionedTask> removeQueuedIf(Predicate<TaskRef> which) {
        List<PartitionedTask> out = new ArrayList<>();
        lock.lock();
        try {
            for (Partition partition : partitions.values()) {
                partition.queue.removeIf(task -> {
                    if (which.test(task.taskRef())) {
                        out.add(task);
                        return true;
                    }
                    return false;
                });
            }
            if (!out.isEmpty()) {
                totalQueued -= out.size();
                notFull.signalAll();
            }
            return out;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Runnable poll() {
        lock.lock();
        try {
            for (Partition partition : partitions.values()) {
                PartitionedTask task = partition.queue.pollFirst();
                if (task != null) {
                    totalQueued--;
                    notFull.signalAll();
                    return task;
                }
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Runnable peek() {
        lock.lock();
        try {
            for (Partition partition : partitions.values()) {
                PartitionedTask task = partition.queue.peekFirst();
                if (task != null) {
                    return task;
                }
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean remove(Object o) {
        if (!(o instanceof PartitionedTask task)) {
            return false;
        }
        lock.lock();
        try {
            Partition partition = partitions.get(task.partitionKey());
            if (partition != null && partition.queue.remove(task)) {
                totalQueued--;
                notFull.signalAll();
                return true;
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int size() {
        lock.lock();
        try {
            return totalQueued;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int remainingCapacity() {
        lock.lock();
        try {
            return depth - totalQueued;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int drainTo(Collection<? super Runnable> c) {
        return drainTo(c, Integer.MAX_VALUE);
    }

    @Override
    public int drainTo(Collection<? super Runnable> c, int maxElements) {
        lock.lock();
        try {
            int drained = 0;
            for (Partition partition : partitions.values()) {
                while (drained < maxElements && !partition.queue.isEmpty()) {
                    c.add(partition.queue.pollFirst());
                    totalQueued--;
                    drained++;
                }
            }
            notFull.signalAll();
            return drained;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Iterator<Runnable> iterator() {
        lock.lock();
        try {
            List<Runnable> all = new ArrayList<>(totalQueued);
            partitions.values().forEach(partition -> all.addAll(partition.queue));
            return Collections.unmodifiableList(all).iterator();
        } finally {
            lock.unlock();
        }
    }

    private boolean enqueueLocked(PartitionedTask task) {
        Partition partition = partitionLocked(task.partitionKey());
        if (totalQueued >= depth || partition.queued() >= depth) {
            return false;
        }
        partition.queue.addLast(task);
        totalQueued++;
        available.signalAll();
        return true;
    }

    private Partition partitionLocked(String key) {
        return partitions.computeIfAbsent(key, k -> new Partition(k, initialAllotment, runningListeners.apply(k)));
    }

    private static PartitionedTask asTask(Runnable runnable) {
        Objects.requireNonNull(runnable, "task");
        if (runnable instanceof PartitionedTask task) {
            return task;
        }
        return new PartitionedTask(new TaskRef("", "", null), runnable);
    }

    private Runnable takeLocked() {
        Partition target = chooser.choose(lastPartitionStillListed());
        if (target == null) {
            lastPartitionServedByThisWorker.remove();
            return null;
        }
        PartitionedTask task = target.queue.pollFirst();
        totalQueued--;
        target.started();
        target.taken++;
        if (target.active >= target.allotment) {
            target.saturated = true;
        }
        lastPartitionServedByThisWorker.set(target);
        notFull.signalAll();
        return () -> {
            try {
                task.run();
            } finally {
                finished(target);
            }
        };
    }

    private Partition lastPartitionStillListed() {
        Partition last = lastPartitionServedByThisWorker.get();
        return last != null && partitions.get(last.key) == last ? last : null;
    }

    private void finished(Partition partition) {
        lock.lock();
        try {
            partition.finished();
            available.signalAll();
        } finally {
            lock.unlock();
        }
    }
}
