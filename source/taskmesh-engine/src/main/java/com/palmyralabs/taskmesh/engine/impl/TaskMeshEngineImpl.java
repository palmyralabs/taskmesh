/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import java.util.Collection;
import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.ActorType;
import com.palmyralabs.taskmesh.api.AuditEvent;
import com.palmyralabs.taskmesh.api.AuditEventSink;
import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.DuplicateEnqueueException;
import com.palmyralabs.taskmesh.api.ClaimCheck;
import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ClaimVerdict;
import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.Classification;
import com.palmyralabs.taskmesh.api.FailureClassifier;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.HistoryEvent;
import com.palmyralabs.taskmesh.api.HistoryEventType;
import com.palmyralabs.taskmesh.api.HistoryWriter;
import com.palmyralabs.taskmesh.api.Incident;
import com.palmyralabs.taskmesh.api.IncidentStore;
import com.palmyralabs.taskmesh.api.MetricsReporter;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.ProcessorRegistry;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.api.TaskLedger;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.api.TransactionRunner;
import com.palmyralabs.taskmesh.api.TerminalOutcome;
import com.palmyralabs.taskmesh.api.TerminalDisposition;
import com.palmyralabs.taskmesh.api.TimeoutPolicy;
import com.palmyralabs.taskmesh.engine.ExecutionLane;
import com.palmyralabs.taskmesh.engine.TaskMeshEngine;
import com.palmyralabs.taskmesh.exception.TaskInterruptedException;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
public class TaskMeshEngineImpl implements TaskMeshEngine {

    private final TaskOutcomeLog outcomes = new TaskOutcomeLog();
    private final RateLimitedLog cycleFailures = new RateLimitedLog(log);

    private final NodeInfoProvider nodeInfoProvider;
    private final ProcessorRegistry processorRegistry;
    private final List<String> taskTypes;
    private final ClaimStrategy claimStrategy;
    private final HeartbeatStrategy heartbeatStrategy;
    private final TaskLedger taskLedger;
    private final BacklogPromoter backlogPromoter;
    private final FailureClassifier failureClassifier;
    private final PauseController pauseController;
    private final HistoryWriter historyWriter;
    private final AuditEventSink auditEventSink;
    private final IncidentStore incidentStore;
    private final MetricsReporter metricsReporter;
    private final TimeoutPolicy timeoutPolicy;
    private final PayloadProviderFactory payloadProviderFactory;
    private final SchedulingConfig schedulingConfig;
    private final TransactionRunner transactionRunner;

    private volatile ClaimCheck claimCheck = ClaimCheck.NONE;
    private volatile com.palmyralabs.taskmesh.api.PressureSink pressureSink = com.palmyralabs.taskmesh.api.PressureSink.NONE;
    private volatile RetryPolicy holdFloorPolicy;

    private final FifoPriorityQueueImpl executionQueue;
    private final ThreadPoolExecutor workerPool;
    private final ExecutionLane lane;
    private final ThreadPoolExecutor priorityPool;
    private final LinkedBlockingQueue<Runnable> priorityQueue;
    private final InFlightSet inFlightSet = new InFlightSet();
    private final ScheduledExecutorService pollerScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "taskmesh-poller");
        thread.setDaemon(true);
        return thread;
    });
    private final ScheduledExecutorService backlogScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "taskmesh-backlog-promoter");
        thread.setDaemon(true);
        return thread;
    });

    private final Object poolResizeLock = new Object();

    private volatile boolean shutdownRequested = false;
    private final AtomicReference<Status> status = new AtomicReference<>(Status.STOPPED);

    private final AtomicLong queueConsumed = new AtomicLong();
    private final PollCadence pollCadence;

    public TaskMeshEngineImpl(NodeInfoProvider nodeInfoProvider, ProcessorRegistry processorRegistry,
            List<String> taskTypes, ClaimStrategy claimStrategy, HeartbeatStrategy heartbeatStrategy,
            TaskLedger taskLedger, BacklogPromoter backlogPromoter, FailureClassifier failureClassifier,
            PauseController pauseController, HistoryWriter historyWriter, AuditEventSink auditEventSink,
            IncidentStore incidentStore, MetricsReporter metricsReporter, TimeoutPolicy timeoutPolicy,
            PayloadProviderFactory payloadProviderFactory, SchedulingConfig schedulingConfig,
            TransactionRunner transactionRunner) {
        this(nodeInfoProvider, processorRegistry, taskTypes, claimStrategy, heartbeatStrategy, taskLedger,
                backlogPromoter, failureClassifier, pauseController, historyWriter, auditEventSink, incidentStore,
                metricsReporter, timeoutPolicy, payloadProviderFactory, schedulingConfig, transactionRunner, null);
    }

    public TaskMeshEngineImpl(NodeInfoProvider nodeInfoProvider, ProcessorRegistry processorRegistry,
            List<String> taskTypes, ClaimStrategy claimStrategy, HeartbeatStrategy heartbeatStrategy,
            TaskLedger taskLedger, BacklogPromoter backlogPromoter, FailureClassifier failureClassifier,
            PauseController pauseController, HistoryWriter historyWriter, AuditEventSink auditEventSink,
            IncidentStore incidentStore, MetricsReporter metricsReporter, TimeoutPolicy timeoutPolicy,
            PayloadProviderFactory payloadProviderFactory, SchedulingConfig schedulingConfig,
            TransactionRunner transactionRunner, ExecutionLane lane) {
        this.lane = lane;
        this.nodeInfoProvider = nodeInfoProvider;
        this.processorRegistry = processorRegistry;
        this.taskTypes = taskTypes;
        this.claimStrategy = claimStrategy;
        this.heartbeatStrategy = heartbeatStrategy;
        this.taskLedger = taskLedger;
        this.backlogPromoter = backlogPromoter;
        this.failureClassifier = failureClassifier;
        this.pauseController = pauseController;
        this.historyWriter = historyWriter;
        this.auditEventSink = auditEventSink;
        this.incidentStore = incidentStore;
        this.metricsReporter = metricsReporter;
        this.timeoutPolicy = timeoutPolicy;
        this.payloadProviderFactory = payloadProviderFactory;
        this.schedulingConfig = schedulingConfig;
        this.transactionRunner = transactionRunner;

        int regularCapacity = Math.max(1,
                schedulingConfig.getQueueCapacity() - SchedulingConfig.PRIORITY_QUEUE_CAPACITY);
        this.executionQueue = new FifoPriorityQueueImpl(SchedulingConfig.PRIORITY_QUEUE_CAPACITY, regularCapacity);
        this.pollCadence = new PollCadence(schedulingConfig, regularCapacity, nodeInfoProvider.nodeId());
        this.workerPool = buildWorkerPool();
        if (lane != null) {
            this.priorityQueue = new LinkedBlockingQueue<>(SchedulingConfig.PRIORITY_QUEUE_CAPACITY);
            this.priorityPool = buildPriorityPool(priorityQueue);
        } else {
            this.priorityQueue = null;
            this.priorityPool = null;
        }
    }

    private ThreadPoolExecutor buildPriorityPool(LinkedBlockingQueue<Runnable> queue) {
        AtomicInteger threadCount = new AtomicInteger();
        int size = SchedulingConfig.PRIORITY_POOL_SIZE;
        ThreadPoolExecutor executor = new ThreadPoolExecutor(size, size, 60L, TimeUnit.SECONDS, queue, runnable -> {
            Thread thread = new Thread(runnable,
                    "taskmesh-" + nodeInfoProvider.nodeId() + "-priority-" + threadCount.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        executor.prestartAllCoreThreads();
        return executor;
    }

    private ThreadPoolExecutor buildWorkerPool() {
        AtomicInteger threadCount = new AtomicInteger();
        int ceiling = schedulingConfig.getWorkerPoolSize();
        int configuredInitial = schedulingConfig.getInitialPoolSize();
        int initial = configuredInitial <= 0 ? ceiling : Math.max(1, Math.min(configuredInitial, ceiling));
        ThreadPoolExecutor executor = new ThreadPoolExecutor(initial, ceiling, 60L, TimeUnit.SECONDS,
                lane != null ? lane.workQueue() : executionQueue, runnable -> {
                    Thread thread = new Thread(runnable,
                            "taskmesh-" + nodeInfoProvider.nodeId() + "-worker-" + threadCount.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        executor.prestartAllCoreThreads();
        return executor;
    }

    public void setClaimCheck(ClaimCheck claimCheck, RetryPolicy holdFloorPolicy) {
        this.claimCheck = claimCheck == null ? ClaimCheck.NONE : claimCheck;
        this.holdFloorPolicy = holdFloorPolicy;
    }

    public void setPressureSink(com.palmyralabs.taskmesh.api.PressureSink sink) {
        this.pressureSink = sink == null ? com.palmyralabs.taskmesh.api.PressureSink.NONE : sink;
    }

    @Override
    public void start() {
        shutdownRequested = false;
        status.set(Status.RUNNING);
        pauseController.start();
        log.info("taskmesh engine starting, nodeId={}, clusterPaused={}", nodeInfoProvider.nodeId(),
                pauseController.isPauseRequested());
        long intervalMillis = TimeUnit.SECONDS.toMillis(schedulingConfig.getQueryIntervalSeconds());
        if (lane != null) {
            pollerScheduler.schedule(this::lanePollCycle, 0, TimeUnit.MILLISECONDS);
        } else if (schedulingConfig.isAdaptivePolling()) {
            pollCadence.reset(queueConsumed.get(), System.nanoTime());
            pollerScheduler.schedule(this::adaptivePollCycle, 0, TimeUnit.MILLISECONDS);
        } else {
            pollerScheduler.scheduleWithFixedDelay(guarded("poller", this::pollOnce), 0, intervalMillis,
                    TimeUnit.MILLISECONDS);
        }
        long backlogIntervalMillis = TimeUnit.SECONDS.toMillis(schedulingConfig.getBacklogIntervalSeconds());
        backlogScheduler.scheduleWithFixedDelay(guarded("backlog promoter", this::promoteBacklogOnce), 0,
                backlogIntervalMillis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        log.info("taskmesh engine stopping, nodeId={}", nodeInfoProvider.nodeId());
        shutdownRequested = true;
        status.set(Status.DRAINING);
        pollerScheduler.shutdownNow();
        backlogScheduler.shutdownNow();
        if (lane != null) {
            lane.clear(inFlightSet::remove);
            priorityPool.shutdown();
        }
        workerPool.shutdown();
        try {
            if (!workerPool.awaitTermination(schedulingConfig.getShutdownWaitSeconds(), TimeUnit.SECONDS)) {
                log.warn("taskmesh engine stopping with tasks still running after {} s; their leases will "
                        + "recover them", schedulingConfig.getShutdownWaitSeconds());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pauseController.stop();
            status.set(Status.STOPPED);
        }
    }

    @Override
    public Status getStatus() {
        return status.get();
    }

    @Override
    public void adjustPoolSize(int size) {
        int ceiling = schedulingConfig.getWorkerPoolSize();
        int bounded = Math.max(1, Math.min(size, ceiling));
        synchronized (poolResizeLock) {
            int current = workerPool.getCorePoolSize();
            if (bounded == current) {
                return;
            }
            if (bounded > current) {
                workerPool.setMaximumPoolSize(bounded);
                workerPool.setCorePoolSize(bounded);
                workerPool.prestartAllCoreThreads();
            } else {
                workerPool.setCorePoolSize(bounded);
                workerPool.setMaximumPoolSize(bounded);
            }
            log.debug("worker pool resized {} -> {} on node {}", current, bounded, nodeInfoProvider.nodeId());
        }
    }

    @Override
    public int currentPoolSize() {
        return workerPool.getCorePoolSize();
    }

    @Override
    public int queuedTaskCount() {
        return lane != null ? lane.workQueue().size() + priorityQueue.size() : executionQueue.size();
    }

    @Override
    public int activeTaskCount() {
        return workerPool.getActiveCount() + (priorityPool != null ? priorityPool.getActiveCount() : 0);
    }

    @Override
    public void pause(String performedBy) {
        pauseController.requestPause();
        auditEventSink.record(new AuditEvent("PAUSE_REQUESTED", null, ActorType.APPLICATION_USER, performedBy,
                "Cluster pause requested", Instant.now()));
    }

    @Override
    public void resume(String performedBy) {
        pauseController.resume();
        auditEventSink.record(new AuditEvent("RESUME_REQUESTED", null, ActorType.APPLICATION_USER, performedBy,
                "Cluster resume requested", Instant.now()));
    }

    @Override
    public void rerun(TaskRef taskRef, String performedBy) {
        taskLedger.rerun(taskRef);
        incidentStore.resolve(taskRef, performedBy);
        auditEventSink.record(new AuditEvent("TASK_RERUN", taskRef, ActorType.APPLICATION_USER, performedBy,
                "Task manually requeued for rerun", Instant.now()));
        if (inFlightSet.add(taskRef)) {
            boolean pushed = offerRegular(taskRef);
            if (!pushed) {
                inFlightSet.remove(taskRef);
            }
        }
    }

    private boolean offerRegular(TaskRef taskRef) {
        return lane != null ? lane.offer(taskRef, dispatchTask(taskRef))
                : executionQueue.offerRegular(dispatchTask(taskRef));
    }

    @Override
    public void resolveIncident(TaskRef taskRef, String performedBy) {
        incidentStore.resolve(taskRef, performedBy);
        auditEventSink.record(new AuditEvent("INCIDENT_RESOLVED", taskRef, ActorType.APPLICATION_USER, performedBy,
                "Incident manually resolved", Instant.now()));
    }

    @Override
    public void enqueue(TaskRef taskRef) {
        persist(taskRef);
        if (lane != null ? !lane.acceptsDirectPush() : executionQueue.isRegularHalfFull()) {
            return;
        }
        if (!inFlightSet.add(taskRef)) {
            return;
        }
        boolean pushed = offerRegular(taskRef);
        if (!pushed) {
            inFlightSet.remove(taskRef);
        }
    }

    @Override
    public void execute(TaskRef taskRef) {
        persist(taskRef);
        offerToPriorityLane(taskRef);
    }

    @Override
    public void enqueueAll(Collection<TaskRef> taskRefs) {
        if (taskRefs.isEmpty()) {
            return;
        }
        String nodeId = nodeInfoProvider.nodeId();
        try {
            transactionRunner.call(() -> {
                for (TaskRef taskRef : taskRefs) {
                    taskLedger.enqueue(taskRef);
                    backlogPromoter.onEnqueue(taskRef, nodeId);
                }
                return null;
            });
        } catch (DuplicateEnqueueException e) {
            outcomes.bulkEnqueueRaceLost(taskRefs.size(), e.getMessage());
            taskRefs.forEach(this::persist);
        }
    }

    @Override
    public void executePriority(TaskRef taskRef) {
        try {
            transactionRunner.call(() -> {
                taskLedger.enqueue(taskRef);
                backlogPromoter.onPriorityEnqueue(taskRef, nodeInfoProvider.nodeId());
                return null;
            });
        } catch (DuplicateEnqueueException e) {
            outcomes.enqueueRaceLost(taskRef);
        }
        offerToPriorityLane(taskRef);
    }

    private void offerToPriorityLane(TaskRef taskRef) {
        if (!inFlightSet.add(taskRef)) {
            return;
        }
        boolean pushed;
        try {
            pushed = lane != null
                    ? priorityQueue.offer(dispatchTask(taskRef), schedulingConfig.getPriorityOfferTimeoutMillis(),
                            TimeUnit.MILLISECONDS)
                    : executionQueue.offerPriority(dispatchTask(taskRef),
                            schedulingConfig.getPriorityOfferTimeoutMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pushed = false;
        }
        if (!pushed) {
            inFlightSet.remove(taskRef);
            outcomes.priorityLaneFull(taskRef);
        }
    }

    private void pollOnce() {
        if (pauseController.isPauseRequested()) {
            return;
        }
        int available = pollCadence.pageSize(executionQueue.regularRemainingCapacity(),
                schedulingConfig.getBatchSize());
        if (available <= 0) {
            return;
        }
        List<TaskRef> pending = taskLedger.pullPending(Instant.now(), available);
        for (TaskRef taskRef : pending) {
            if (!processorRegistry.isRegistered(taskRef.taskType())) {
                continue;
            }
            submitFromPoller(taskRef);
        }
    }

    private Runnable guarded(String what, Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (Exception e) {
                cycleFailures.error("{} cycle failed on node {}; the schedule continues and will retry next cycle",
                        what, nodeInfoProvider.nodeId(), e);
            } catch (Error e) {
                log.error("{} cycle hit a JVM error on node {}; this schedule has stopped", what,
                        nodeInfoProvider.nodeId(), e);
                throw e;
            }
        };
    }

    private void adaptivePollCycle() {
        guarded("poller", this::pollOnce).run();
        long delay = pollCadence.nextDelayMillis(queueConsumed.get(), System.nanoTime());
        if (shutdownRequested) {
            return;
        }
        try {
            pollerScheduler.schedule(this::adaptivePollCycle, delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException stopping) {
        }
    }

    private void lanePollCycle() {
        long[] delay = { schedulingConfig.getQueryIntervalSeconds() * 1000L };
        guarded("poller", () -> {
            if (pauseController.isPauseRequested()) {
                return;
            }
            delay[0] = lane.poll(Instant.now(), this::submitToLane, inFlightSet::remove);
        }).run();
        if (shutdownRequested) {
            return;
        }
        try {
            pollerScheduler.schedule(this::lanePollCycle, Math.max(1, delay[0]), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException stopping) {
        }
    }

    private boolean submitToLane(TaskRef taskRef) {
        if (!processorRegistry.isRegistered(taskRef.taskType())) {
            return false;
        }
        if (!inFlightSet.add(taskRef)) {
            return false;
        }
        boolean pushed = lane.offer(taskRef, dispatchTask(taskRef));
        if (!pushed) {
            inFlightSet.remove(taskRef);
        }
        return pushed;
    }

    private void promoteBacklogOnce() {
        if (pauseController.isPauseRequested()) {
            return;
        }
        for (String taskType : taskTypes) {
            backlogPromoter.promote(taskType, Instant.now(), schedulingConfig.getBacklogBatchSize());
        }
    }

    private void submitFromPoller(TaskRef taskRef) {
        if (!inFlightSet.add(taskRef)) {
            return;
        }
        boolean pushed = executionQueue.offerFromPoller(dispatchTask(taskRef));
        if (!pushed) {
            inFlightSet.remove(taskRef);
        }
    }

    private Runnable dispatchTask(TaskRef taskRef) {
        return () -> {
            queueConsumed.incrementAndGet();
            try {
                attempt(taskRef);
            } finally {
                inFlightSet.remove(taskRef);
            }
        };
    }

    private static final String RETRY_BUDGET_EXHAUSTED = "RETRY_BUDGET_EXHAUSTED";
    private static final String YIELDED = "YIELDED";
    private static final String HELD = "HELD";
    static final String CANCELLED = "CANCELLED";
    static final java.time.Duration FALLBACK_HOLD_FLOOR = java.time.Duration.ofMinutes(1);

    private void attempt(TaskRef taskRef) {
        if (pauseController.isPauseRequested()) {
            return;
        }
        ClaimOutcome claimOutcome = claimAndNotify(taskRef);
        if (claimOutcome == ClaimOutcome.LOST) {
            return;
        }
        AttemptCounters counters = taskLedger.counters(taskRef);
        if (claimOutcome == ClaimOutcome.EXHAUSTED) {
            terminatedAtClaim(taskRef, counters);
            return;
        }
        metricsReporter.taskClaimed(taskRef.taskType());
        if (!processorRegistry.isRegistered(taskRef.taskType())) {
            noProcessor(taskRef, counters);
            return;
        }
        execute(taskRef, counters, processorRegistry.lookup(taskRef.taskType()));
    }

    private void terminatedAtClaim(TaskRef taskRef, AttemptCounters counters) {
        outcomes.terminatedAtClaim(taskRef, counters);
        incidentStore.open(new Incident(taskRef, RETRY_BUDGET_EXHAUSTED,
                "Retry budget exhausted with no reported outcome — the previous execution's node "
                        + "lost its lease or died without releasing",
                Instant.now()));
        history(taskRef, counters, HistoryEventType.FAILED, RETRY_BUDGET_EXHAUSTED);
        metricsReporter.taskFailed(taskRef.taskType(), RETRY_BUDGET_EXHAUSTED);
    }

    private void noProcessor(TaskRef taskRef, AttemptCounters counters) {
        outcomes.noProcessor(taskRef);
        incidentStore.open(new Incident(taskRef, "NO_PROCESSOR",
                "No TaskProcessor registered for task type '" + taskRef.taskType() + "'", Instant.now()));
        claimStrategy.release(taskRef, ReleaseRequest.failedTerminal("NO_PROCESSOR", "No TaskProcessor registered"));
        history(taskRef, counters, HistoryEventType.FAILED, "NO_PROCESSOR");
    }

    private void execute(TaskRef taskRef, AttemptCounters counters, TaskProcessor processor) {
        Duration timeout = timeoutPolicy.timeoutFor(taskRef.taskType());
        Instant deadline = Instant.now().plus(timeout);
        DefaultTaskContext ctx = new DefaultTaskContext(taskRef, counters,
                payloadProviderFactory.getProvider(taskRef.taskType()), heartbeatStrategy, pauseController,
                () -> shutdownRequested, transactionRunner, schedulingConfig.getRenewIntervalMillis());
        ctx.setPressureSink(pressureSink);
        ClaimCheck check = claimCheck;
        if (check != ClaimCheck.NONE) {
            switch (verdict(check, ctx)) {
            case HOLD -> {
                hold(taskRef, counters, check, processor, ctx);
                return;
            }
            case CANCEL -> {
                cancel(taskRef, counters, processor, ctx);
                return;
            }
            case CONTINUE -> {
            }
            }
        }
        history(taskRef, counters, HistoryEventType.STARTED, null);
        Instant startedAt = Instant.now();
        try {
            transactionRunner.call(() -> {
                processor.onStart(ctx);
                return null;
            });
            processor.process(ctx);
            if (!ctx.isOwnershipValid()) {
                ownershipLost(taskRef, counters, null);
                return;
            }
            if (Instant.now().isAfter(deadline)) {
                incidentStore.open(new Incident(taskRef, "TIMEOUT_EXCEEDED",
                        "Task exceeded its declared timeout of " + timeout, Instant.now()));
            }
            completed(taskRef, counters, processor, ctx, startedAt);
        } catch (Exception failure) {
            if (!ctx.isOwnershipValid()) {
                ownershipLost(taskRef, counters, summarize(failure));
            } else if (isConfirmedYield(taskRef, failure)) {
                yieldWork(taskRef, counters, failure, processor, ctx);
            } else {
                handleFailure(taskRef, counters, failure, processor, ctx);
            }
        } catch (Error error) {
            jvmError(taskRef, counters, error, processor, ctx);
            throw error;
        }
    }

    private ClaimVerdict verdict(ClaimCheck check, DefaultTaskContext ctx) {
        try {
            ClaimVerdict verdict = check.check(ctx);
            return verdict == null ? ClaimVerdict.CONTINUE : verdict;
        } catch (RuntimeException e) {
            outcomes.claimCheckFailed(ctx.taskRef(), e);
            return ClaimVerdict.CONTINUE;
        }
    }

    private void hold(TaskRef taskRef, AttemptCounters counters, ClaimCheck check, TaskProcessor processor,
            DefaultTaskContext ctx) {
        Instant until = holdUntil(check, ctx);
        ReleaseOutcome outcome = releaseAndNotify(taskRef, ReleaseRequest.heldUntil(HELD, until), counters, processor,
                ctx);
        if (outcome == ReleaseOutcome.LOST_OWNERSHIP) {
            ownershipLost(taskRef, counters, HELD);
            return;
        }
        history(taskRef, counters, HistoryEventType.HELD, "until " + until);
    }

    private Instant holdUntil(ClaimCheck check, DefaultTaskContext ctx) {
        RetryPolicy policy = holdFloorPolicy;
        Instant floor = policy != null ? policy.nextRetryAt(1) : Instant.now().plus(FALLBACK_HOLD_FLOOR);
        try {
            Instant asked = check.nextRetryAt(ctx);
            return asked != null && asked.isAfter(floor) ? asked : floor;
        } catch (RuntimeException e) {
            outcomes.holdTimeFailed(ctx.taskRef(), floor, e);
            return floor;
        }
    }

    private void cancel(TaskRef taskRef, AttemptCounters counters, TaskProcessor processor, DefaultTaskContext ctx) {
        ReleaseOutcome outcome = releaseAndNotify(taskRef,
                ReleaseRequest.failedTerminal(CANCELLED, "Cancelled by the claim check"), counters, processor, ctx);
        if (outcome == ReleaseOutcome.LOST_OWNERSHIP) {
            ownershipLost(taskRef, counters, CANCELLED);
            return;
        }
        history(taskRef, counters, HistoryEventType.FAILED, CANCELLED);
        metricsReporter.taskFailed(taskRef.taskType(), CANCELLED);
    }

    private void completed(TaskRef taskRef, AttemptCounters counters, TaskProcessor processor, DefaultTaskContext ctx,
            Instant startedAt) {
        releaseAndNotify(taskRef, ReleaseRequest.completed(), counters, processor, ctx);
        history(taskRef, counters, HistoryEventType.COMPLETED, null);
        metricsReporter.taskCompleted(taskRef.taskType(), Duration.between(startedAt, Instant.now()));
    }

    private void ownershipLost(TaskRef taskRef, AttemptCounters counters, String detail) {
        outcomes.ownershipLost(taskRef, detail);
        history(taskRef, counters, HistoryEventType.OWNERSHIP_LOST, detail);
    }

    private void jvmError(TaskRef taskRef, AttemptCounters counters, Error error, TaskProcessor processor,
            DefaultTaskContext ctx) {
        if (!ctx.isOwnershipValid()) {
            ownershipLost(taskRef, counters, summarize(error));
            return;
        }
        incidentStore.open(new Incident(taskRef, "PROCESSOR_ERROR", summarize(error), Instant.now()));
        releaseAndNotify(taskRef, ReleaseRequest.failedTerminal("PROCESSOR_ERROR", summarize(error)), counters,
                processor, ctx);
        history(taskRef, counters, HistoryEventType.FAILED, "PROCESSOR_ERROR");
        metricsReporter.taskFailed(taskRef.taskType(), "PROCESSOR_ERROR");
        outcomes.failedTerminally(taskRef, "PROCESSOR_ERROR");
    }

    private void history(TaskRef taskRef, AttemptCounters counters, HistoryEventType type, String detail) {
        recordHistory(new HistoryEvent(taskRef, counters.attemptCount(), counters.retryCount(), type, detail,
                Instant.now(), nodeInfoProvider.nodeId()));
    }

    private void persist(TaskRef taskRef) {
        try {
            transactionRunner.call(() -> {
                taskLedger.enqueue(taskRef);
                backlogPromoter.onEnqueue(taskRef, nodeInfoProvider.nodeId());
                return null;
            });
        } catch (DuplicateEnqueueException e) {
            outcomes.enqueueRaceLost(taskRef);
        }
    }

    private ClaimOutcome claimAndNotify(TaskRef taskRef) {
        TaskProcessor processor = processorRegistry.isRegistered(taskRef.taskType())
                ? processorRegistry.lookup(taskRef.taskType())
                : null;
        return transactionRunner.call(() -> {
            ClaimOutcome outcome = claimStrategy.claim(taskRef);
            if (outcome == ClaimOutcome.EXHAUSTED && processor != null) {
                processor.onTerminal(new DefaultTerminalContext(taskRef, taskLedger.counters(taskRef), null,
                        TerminalOutcome.FAILED_EXHAUSTED, RETRY_BUDGET_EXHAUSTED,
                        "Retry budget exhausted with no reported outcome — the previous execution's "
                                + "node lost its lease or died without releasing",
                        nodeInfoProvider.nodeId(), Instant.now()));
            }
            return outcome;
        });
    }

    private ReleaseOutcome releaseAndNotify(TaskRef taskRef, ReleaseRequest request, AttemptCounters counters,
            TaskProcessor processor, DefaultTaskContext ctx) {
        return transactionRunner.call(() -> {
            ReleaseOutcome outcome = claimStrategy.release(taskRef, request);
            TerminalOutcome terminal = terminalOutcomeOf(request.disposition(), outcome);
            if (terminal != null && processor != null) {
                processor.onTerminal(new DefaultTerminalContext(taskRef, counters,
                        ctx == null ? null : ctx.payloadIfLoaded(), terminal, request.reasonCode(),
                        request.errorSummary(), nodeInfoProvider.nodeId(), Instant.now()));
            }
            return outcome;
        });
    }

    private static TerminalOutcome terminalOutcomeOf(TerminalDisposition disposition, ReleaseOutcome outcome) {
        if (outcome == ReleaseOutcome.LOST_OWNERSHIP) {
            return null;
        }
        if (outcome == ReleaseOutcome.EXHAUSTED) {
            return TerminalOutcome.FAILED_EXHAUSTED;
        }
        return switch (disposition) {
        case COMPLETED -> TerminalOutcome.COMPLETED;
        case FAILED_TERMINAL -> TerminalOutcome.FAILED_NONRETRYABLE;
        case RETRY, YIELD -> null;
        };
    }

    private void recordHistory(HistoryEvent event) {
        try {
            historyWriter.record(event);
        } catch (Exception e) {
            log.error("attempt history could not record {} for {}; that attempt is missing from the history",
                    event.type(), event.taskRef(), e);
        }
    }

    private boolean isConfirmedYield(TaskRef taskRef, Throwable failure) {
        TaskInterruptedException interrupted = null;
        for (Throwable t = failure; t != null && interrupted == null; t = t.getCause()) {
            if (t instanceof TaskInterruptedException tie) {
                interrupted = tie;
            }
        }
        if (interrupted == null || !interrupted.isYield()) {
            return false;
        }
        if (shutdownRequested || pauseController.isPauseRequested()) {
            return true;
        }
        outcomes.yieldRefused(taskRef, interrupted.getMessage());
        return false;
    }

    private void yieldWork(TaskRef taskRef, AttemptCounters counters, Exception failure, TaskProcessor processor,
            DefaultTaskContext ctx) {
        ReleaseOutcome outcome = releaseAndNotify(taskRef, ReleaseRequest.yielded(YIELDED, summarize(failure)),
                counters, processor, ctx);
        HistoryEventType type = outcome == ReleaseOutcome.LOST_OWNERSHIP ? HistoryEventType.OWNERSHIP_LOST
                : HistoryEventType.YIELDED;
        history(taskRef, counters, type, summarize(failure));
        if (outcome != ReleaseOutcome.LOST_OWNERSHIP) {
            metricsReporter.taskYielded(taskRef.taskType(), summarize(failure));
        }
    }

    private void handleFailure(TaskRef taskRef, AttemptCounters counters, Exception failure, TaskProcessor processor,
            DefaultTaskContext ctx) {
        Classification classification = failureClassifier.classify(failure);
        ReleaseRequest request = classification.retryable()
                ? ReleaseRequest.retry(classification.reasonCode(), summarize(failure))
                : ReleaseRequest.failedTerminal(classification.reasonCode(), summarize(failure));

        ReleaseOutcome outcome = releaseAndNotify(taskRef, request, counters, processor, ctx);

        switch (outcome) {
        case LOST_OWNERSHIP -> ownershipLost(taskRef, counters, summarize(failure));
        case OK -> {
            if (classification.retryable()) {
                history(taskRef, counters, HistoryEventType.RETRIED, classification.reasonCode());
                metricsReporter.taskRetried(taskRef.taskType(), classification.reasonCode());
            } else {
                openTerminalIncident(taskRef, counters, classification, failure);
            }
        }
        case EXHAUSTED -> openTerminalIncident(taskRef, counters, classification, failure);
        }
    }

    private void openTerminalIncident(TaskRef taskRef, AttemptCounters counters, Classification classification,
            Exception failure) {
        String reasonCode = classification.reasonCode();
        incidentStore.open(new Incident(taskRef, reasonCode, summarize(failure), Instant.now()));
        history(taskRef, counters, HistoryEventType.FAILED, reasonCode);
        metricsReporter.taskFailed(taskRef.taskType(), reasonCode);
        outcomes.failedTerminally(taskRef, reasonCode);
    }

    private static String summarize(Throwable failure) {
        String message = failure.getMessage();
        return message != null ? message : failure.getClass().getSimpleName();
    }
}
