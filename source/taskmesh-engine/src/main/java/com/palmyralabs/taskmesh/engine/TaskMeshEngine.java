/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine;

import com.palmyralabs.taskmesh.api.AuditEventSink;
import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.FailureClassifier;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.HistoryWriter;
import com.palmyralabs.taskmesh.api.IncidentStore;
import com.palmyralabs.taskmesh.api.MetricsReporter;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.ProcessorRegistry;
import com.palmyralabs.taskmesh.api.TaskLedger;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.api.TransactionRunner;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TimeoutPolicy;
import com.palmyralabs.taskmesh.engine.impl.DefaultFailureClassifier;
import com.palmyralabs.taskmesh.engine.impl.DefaultNodeInfoProvider;
import com.palmyralabs.taskmesh.engine.impl.DefaultProcessorRegistry;
import com.palmyralabs.taskmesh.engine.impl.FixedTimeoutPolicy;
import com.palmyralabs.taskmesh.engine.impl.SchedulingConfig;
import com.palmyralabs.taskmesh.engine.impl.TaskMeshEngineImpl;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

public interface TaskMeshEngine {

    void start();

    void stop();

    enum Status {
        STOPPED, RUNNING, DRAINING
    }

    Status getStatus();

    void adjustPoolSize(int size);

    int currentPoolSize();

    int queuedTaskCount();

    int activeTaskCount();

    void pause(String performedBy);

    void resume(String performedBy);

    void rerun(TaskRef taskRef, String performedBy);

    void resolveIncident(TaskRef taskRef, String performedBy);

    void enqueue(TaskRef taskRef);

    default void enqueueAll(java.util.Collection<TaskRef> taskRefs) {
        taskRefs.forEach(this::enqueue);
    }

    void execute(TaskRef taskRef);

    default void executePriority(TaskRef taskRef) {
        execute(taskRef);
    }

    static Builder builder() {
        return new Builder();
    }

    class Builder {
        private NodeInfoProvider nodeInfoProvider = new DefaultNodeInfoProvider();
        private List<TaskProcessor> processors;
        private ProcessorRegistry processorRegistry;
        private List<String> taskTypes;
        private ClaimStrategy claimStrategy;
        private HeartbeatStrategy heartbeatStrategy;
        private TaskLedger taskLedger;
        private BacklogPromoter backlogPromoter;
        private FailureClassifier failureClassifier = new DefaultFailureClassifier();
        private PauseController pauseController;
        private HistoryWriter historyWriter;
        private AuditEventSink auditEventSink;
        private IncidentStore incidentStore;
        private MetricsReporter metricsReporter;
        private TimeoutPolicy timeoutPolicy = new FixedTimeoutPolicy(Duration.ofMinutes(5));
        private PayloadProviderFactory payloadProviderFactory;
        private SchedulingConfig schedulingConfig = SchedulingConfig.builder().build();
        private TransactionRunner transactionRunner = TransactionRunner.DIRECT;

        public Builder nodeInfoProvider(NodeInfoProvider nodeInfoProvider) {
            this.nodeInfoProvider = nodeInfoProvider;
            return this;
        }

        public Builder processors(List<TaskProcessor> processors) {
            this.processors = processors;
            return this;
        }

        public Builder processorRegistry(ProcessorRegistry processorRegistry) {
            this.processorRegistry = processorRegistry;
            return this;
        }

        public Builder taskTypes(List<String> taskTypes) {
            this.taskTypes = taskTypes;
            return this;
        }

        public Builder claimStrategy(ClaimStrategy claimStrategy) {
            this.claimStrategy = claimStrategy;
            return this;
        }

        public Builder heartbeatStrategy(HeartbeatStrategy heartbeatStrategy) {
            this.heartbeatStrategy = heartbeatStrategy;
            return this;
        }

        public Builder taskLedger(TaskLedger taskLedger) {
            this.taskLedger = taskLedger;
            return this;
        }

        public Builder backlogPromoter(BacklogPromoter backlogPromoter) {
            this.backlogPromoter = backlogPromoter;
            return this;
        }

        public Builder failureClassifier(FailureClassifier failureClassifier) {
            this.failureClassifier = failureClassifier;
            return this;
        }

        public Builder pauseController(PauseController pauseController) {
            this.pauseController = pauseController;
            return this;
        }

        public Builder historyWriter(HistoryWriter historyWriter) {
            this.historyWriter = historyWriter;
            return this;
        }

        public Builder auditEventSink(AuditEventSink auditEventSink) {
            this.auditEventSink = auditEventSink;
            return this;
        }

        public Builder incidentStore(IncidentStore incidentStore) {
            this.incidentStore = incidentStore;
            return this;
        }

        public Builder metricsReporter(MetricsReporter metricsReporter) {
            this.metricsReporter = metricsReporter;
            return this;
        }

        public Builder timeoutPolicy(TimeoutPolicy timeoutPolicy) {
            this.timeoutPolicy = timeoutPolicy;
            return this;
        }

        public Builder payloadProviderFactory(PayloadProviderFactory payloadProviderFactory) {
            this.payloadProviderFactory = payloadProviderFactory;
            return this;
        }

        public Builder schedulingConfig(SchedulingConfig schedulingConfig) {
            this.schedulingConfig = schedulingConfig;
            return this;
        }

        public Builder transactionRunner(TransactionRunner transactionRunner) {
            this.transactionRunner = transactionRunner;
            return this;
        }

        public Builder executionLane(ExecutionLane executionLane) {
            this.executionLane = executionLane;
            return this;
        }

        private ExecutionLane executionLane;

        public Builder claimCheck(com.palmyralabs.taskmesh.api.ClaimCheck claimCheck,
                com.palmyralabs.taskmesh.api.RetryPolicy holdFloorPolicy) {
            this.claimCheck = claimCheck;
            this.holdFloorPolicy = holdFloorPolicy;
            return this;
        }

        private com.palmyralabs.taskmesh.api.ClaimCheck claimCheck;
        private com.palmyralabs.taskmesh.api.PressureSink pressureSink;

        public Builder pressureSink(com.palmyralabs.taskmesh.api.PressureSink pressureSink) {
            this.pressureSink = pressureSink;
            return this;
        }

        private com.palmyralabs.taskmesh.api.RetryPolicy holdFloorPolicy;

        public TaskMeshEngine build() {
            Objects.requireNonNull(claimStrategy, "claimStrategy is required");
            Objects.requireNonNull(heartbeatStrategy, "heartbeatStrategy is required");
            Objects.requireNonNull(taskLedger, "taskLedger is required");
            Objects.requireNonNull(backlogPromoter, "backlogPromoter is required");
            Objects.requireNonNull(pauseController, "pauseController is required");
            Objects.requireNonNull(historyWriter, "historyWriter is required");
            Objects.requireNonNull(auditEventSink, "auditEventSink is required");
            Objects.requireNonNull(incidentStore, "incidentStore is required");
            Objects.requireNonNull(metricsReporter, "metricsReporter is required");
            Objects.requireNonNull(payloadProviderFactory, "payloadProviderFactory is required");
            if (processorRegistry == null) {
                Objects.requireNonNull(processors, "either processorRegistry or processors is required");
                processorRegistry = new DefaultProcessorRegistry(processors);
            }
            if (taskTypes == null) {
                Objects.requireNonNull(processors,
                        "taskTypes is required when processorRegistry() is supplied directly instead of processors()");
                taskTypes = processors.stream().map(TaskProcessor::taskType).toList();
            }
            TaskMeshEngineImpl engine = new TaskMeshEngineImpl(nodeInfoProvider, processorRegistry, taskTypes,
                    claimStrategy, heartbeatStrategy, taskLedger, backlogPromoter, failureClassifier, pauseController,
                    historyWriter, auditEventSink, incidentStore, metricsReporter, timeoutPolicy,
                    payloadProviderFactory, schedulingConfig, transactionRunner, executionLane);
            engine.setClaimCheck(claimCheck, holdFloorPolicy);
            engine.setPressureSink(pressureSink);
            return engine;
        }
    }
}
