/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pro.starter;

import com.palmyralabs.taskmesh.pro.SpringTransactionRunner;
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
import com.palmyralabs.taskmesh.api.PayloadProvider;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.api.TaskLedger;
import com.palmyralabs.taskmesh.api.TaskProcessor;
import com.palmyralabs.taskmesh.engine.TaskMeshEngine;
import com.palmyralabs.taskmesh.engine.impl.DefaultFailureClassifier;
import com.palmyralabs.taskmesh.engine.impl.DefaultNodeInfoProvider;
import com.palmyralabs.taskmesh.engine.impl.SchedulingConfig;
import com.palmyralabs.taskmesh.pro.ExponentialBackoffRetryPolicy;
import com.palmyralabs.taskmesh.pro.JpaAuditEventSink;
import com.palmyralabs.taskmesh.pro.JpaIncidentStore;
import com.palmyralabs.taskmesh.pro.JpaPauseController;
import com.palmyralabs.taskmesh.pro.NodeHeartbeatWriter;
import com.palmyralabs.taskmesh.pro.NoopBacklogPromoter;
import com.palmyralabs.taskmesh.pro.repository.TmAttemptHistoryRepository;
import com.palmyralabs.taskmesh.pro.repository.TmAuditEventRepository;
import com.palmyralabs.taskmesh.pro.repository.TmControlFlagRepository;
import com.palmyralabs.taskmesh.pro.repository.TmHistoryEventRepository;
import com.palmyralabs.taskmesh.pro.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.pro.repository.TmIncidentRepository;
import com.palmyralabs.taskmesh.pro.repository.TmNodeRepository;
import com.palmyralabs.taskmesh.pro.repository.TmTaskRepository;
import com.palmyralabs.taskmesh.api.PressureBands;
import com.palmyralabs.taskmesh.pressure.PoolLane;
import com.palmyralabs.taskmesh.pressure.PressureEngine;
import com.palmyralabs.taskmesh.pressure.starter.PressureEngines;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.starter.SingleProviderPayloadProviderFactory;
import com.palmyralabs.taskmesh.starter.Slf4jMetricsReporter;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.List;

@AutoConfiguration(after = TaskmeshJpaAutoConfiguration.class)
@EnableConfigurationProperties(TaskmeshProperties.class)
@ConditionalOnBean(TmTaskRepository.class)
@EnableScheduling
@Slf4j(topic = TaskmeshLoggers.ENGINE)
public class TaskmeshEngineAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public NodeInfoProvider nodeInfoProvider(TaskmeshProperties properties) {
        return properties.getNodeId().isBlank() ? new DefaultNodeInfoProvider() : properties::getNodeId;
    }

    @Bean
    @ConditionalOnMissingBean
    public RetryPolicy retryPolicy(TaskmeshProperties properties) {
        return new ExponentialBackoffRetryPolicy(properties.getMaxRetries(),
                Duration.ofMinutes(properties.getBackoffBaseMinutes()),
                Duration.ofMinutes(properties.getBackoffCapMinutes()), properties.getBackoffJitter());
    }

    @Bean
    @ConditionalOnMissingBean
    public MetricsReporter metricsReporter() {
        return new Slf4jMetricsReporter();
    }

    @Bean
    @ConditionalOnMissingBean
    public PauseController pauseController(TmControlFlagRepository repository, TaskmeshProperties properties) {
        return new JpaPauseController(repository, Duration.ofSeconds(properties.getQueryIntervalSeconds()));
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditEventSink auditEventSink(TmAuditEventRepository repository) {
        return new JpaAuditEventSink(repository);
    }

    @Bean
    @ConditionalOnMissingBean
    public IncidentStore incidentStore(TmIncidentRepository repository) {
        return new JpaIncidentStore(repository);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnSingleCandidate(PayloadProvider.class)
    public PayloadProviderFactory payloadProviderFactory(PayloadProvider provider) {
        return new SingleProviderPayloadProviderFactory(provider);
    }

    @Bean
    @ConditionalOnMissingBean(name = "taskmeshTransactionTemplate")
    public TransactionTemplate taskmeshTransactionTemplate(PlatformTransactionManager transactionManager) {
        return new TransactionTemplate(transactionManager);
    }

    @Bean
    @ConditionalOnMissingBean(ClaimStrategy.class)
    public ClaimStrategy claimStrategy(TaskmeshProperties properties, TmTaskRepository taskRepository,
            TmInFlightRepository inFlightRepository,
            @Qualifier("taskmeshTransactionTemplate") TransactionTemplate transactionTemplate,
            NodeInfoProvider nodeInfoProvider, RetryPolicy retryPolicy) {
        return ProfileFactories.claimStrategy(properties.getProfile(), properties, taskRepository, inFlightRepository,
                transactionTemplate, nodeInfoProvider, retryPolicy);
    }

    @Bean
    @ConditionalOnMissingBean(TaskLedger.class)
    public TaskLedger taskLedger(@Qualifier("claimStrategy") ClaimStrategy claimStrategy) {
        return (TaskLedger) claimStrategy;
    }

    @Bean
    @ConditionalOnMissingBean(BacklogPromoter.class)
    public BacklogPromoter backlogPromoter() {
        return new NoopBacklogPromoter();
    }

    @Bean
    @ConditionalOnMissingBean(HeartbeatStrategy.class)
    public HeartbeatStrategy heartbeatStrategy(TaskmeshProperties properties,
            @Qualifier("claimStrategy") ClaimStrategy claimStrategy, IncidentStore incidentStore) {
        return ProfileFactories.heartbeatStrategy(properties.getProfile(), properties, claimStrategy, incidentStore);
    }

    @Bean
    @ConditionalOnMissingBean(HistoryWriter.class)
    public HistoryWriter historyWriter(TaskmeshProperties properties, TmHistoryEventRepository historyEventRepository,
            TmAttemptHistoryRepository attemptHistoryRepository) {
        return ProfileFactories.historyWriter(properties.getProfile(), historyEventRepository,
                attemptHistoryRepository);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(TmNodeRepository.class)
    @ConditionalOnProperty(prefix = "taskmesh", name = "enabled", havingValue = "true", matchIfMissing = true)
    public NodeHeartbeatWriter nodeHeartbeatWriter(TmNodeRepository repository, NodeInfoProvider nodeInfoProvider) {
        return new NodeHeartbeatWriter(repository, nodeInfoProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    public FailureClassifier failureClassifier() {
        return new DefaultFailureClassifier();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "taskmesh.pressure", name = "adjuster")
    public PoolLane poolLane(TaskmeshProperties properties) {
        return new PoolLane(properties.getWorkerPoolSize());
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "taskmesh.pressure", name = "adjuster")
    public PressureEngine pressureEngine(TaskmeshProperties properties, PoolLane lane,
            NodeInfoProvider nodeInfoProvider, ObjectProvider<PressureBands> bands,
            ObjectProvider<ReadingTracker> readingTrackers, ObjectProvider<PressureDetector> detectors,
            ObjectProvider<UsageModeDetector> usageModes, ObjectProvider<PressureAdjuster> adjusters) {
        return PressureEngines.of(properties, lane, nodeInfoProvider.nodeId(), bands, readingTrackers, detectors,
                usageModes, adjusters);
    }

    @Bean(destroyMethod = "stop")
    @ConditionalOnMissingBean
    public TaskMeshEngine taskMeshEngine(TaskmeshProperties properties, NodeInfoProvider nodeInfoProvider,
            List<TaskProcessor> processors, @Qualifier("claimStrategy") ClaimStrategy claimStrategy,
            @Qualifier("taskLedger") TaskLedger taskLedger, BacklogPromoter backlogPromoter,
            HeartbeatStrategy heartbeatStrategy, PauseController pauseController, HistoryWriter historyWriter,
            AuditEventSink auditEventSink, IncidentStore incidentStore, MetricsReporter metricsReporter,
            PayloadProviderFactory payloadProviderFactory, FailureClassifier failureClassifier,
            @Qualifier("taskmeshTransactionTemplate") TransactionTemplate transactionTemplate, RetryPolicy retryPolicy,
            ObjectProvider<com.palmyralabs.taskmesh.api.ClaimCheck> claimCheck, ObjectProvider<PoolLane> poolLane,
            ObjectProvider<PressureEngine> pressureEngine,
            ObjectProvider<com.palmyralabs.taskmesh.api.PressureSink> pressureSink) {
        PoolLane lane = poolLane.getIfAvailable();
        PressureEngine pressure = lane == null ? null : pressureEngine.getIfAvailable();
        boolean steered = pressure != null;
        TaskMeshEngine engine = TaskMeshEngine.builder()
                .transactionRunner(new SpringTransactionRunner(transactionTemplate)).nodeInfoProvider(nodeInfoProvider)
                .processors(processors).claimStrategy(claimStrategy).taskLedger(taskLedger)
                .backlogPromoter(backlogPromoter).heartbeatStrategy(heartbeatStrategy).pauseController(pauseController)
                .historyWriter(historyWriter).auditEventSink(auditEventSink).incidentStore(incidentStore)
                .metricsReporter(metricsReporter).failureClassifier(failureClassifier)
                .payloadProviderFactory(payloadProviderFactory)
                .schedulingConfig(SchedulingConfig.builder().workerPoolSize(properties.getWorkerPoolSize())
                        .initialPoolSize(steered ? properties.getInitialPoolSize() : 0)
                        .batchSize(properties.getBatchSize()).queryIntervalSeconds(properties.getQueryIntervalSeconds())
                        .renewIntervalMillis(properties.renewIntervalMillis())
                        .shutdownWaitSeconds(properties.getShutdownWaitSeconds())
                        .queueCapacity(properties.getQueueCapacity()).adaptivePolling(properties.isAdaptivePolling())
                        .pollMinMillis(properties.getPollMinMillis()).pollMaxMillis(properties.getPollMaxMillis())
                        .build())
                .claimCheck(claimCheck.getIfAvailable(() -> com.palmyralabs.taskmesh.api.ClaimCheck.NONE), retryPolicy)
                .pressureSink(steered ? pressure
                        : pressureSink.getIfAvailable(() -> com.palmyralabs.taskmesh.api.PressureSink.NONE))
                .build();
        if (steered) {
            lane.bindPool(engine::currentPoolSize, engine::activeTaskCount, engine::adjustPoolSize);
            if (properties.isEnabled()) {
                pressure.start();
            }
        }
        if (properties.isEnabled()) {
            engine.start();
        } else {
            log.info("taskmesh.enabled=false — engine wired but not started on this node; "
                    + "it will not poll, claim or execute any task");
        }
        return engine;
    }
}
