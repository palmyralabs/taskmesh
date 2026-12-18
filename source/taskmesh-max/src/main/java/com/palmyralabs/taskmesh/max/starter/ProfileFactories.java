/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.starter;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.HistoryWriter;
import com.palmyralabs.taskmesh.api.IncidentStore;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.engine.impl.SchedulingConfig;
import com.palmyralabs.taskmesh.max.AttemptHistoryWriter;
import com.palmyralabs.taskmesh.max.ExplicitHeartbeatStrategy;
import com.palmyralabs.taskmesh.max.HistoryLevel;
import com.palmyralabs.taskmesh.max.JpaBacklogPromoter;
import com.palmyralabs.taskmesh.max.JpaHeartbeatStrategy;
import com.palmyralabs.taskmesh.max.JpaHistoryWriter;
import com.palmyralabs.taskmesh.max.NoopBacklogPromoter;
import com.palmyralabs.taskmesh.max.PartitionedTaskLedger;
import com.palmyralabs.taskmesh.max.jpa.repository.TmAttemptHistoryRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmHistoryEventRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmTaskRepository;
import com.palmyralabs.taskmesh.pressure.starter.PressureSettings;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;
import com.palmyralabs.taskmesh.starter.WorkloadProfile;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;

final class ProfileFactories {

    private ProfileFactories() {
    }

    static ClaimStrategy claimStrategy(TaskmeshProperties properties, TmTaskRepository taskRepository,
            TmInFlightRepository inFlightRepository, TransactionTemplate transactionTemplate,
            NodeInfoProvider nodeInfoProvider, RetryPolicy retryPolicy,
            com.palmyralabs.taskmesh.api.PartitionHoldFilter holdFilter) {
        PartitionedTaskLedger ledger = claimStrategyUnfiltered(properties, taskRepository, inFlightRepository,
                transactionTemplate, nodeInfoProvider, retryPolicy);
        ledger.setPartitionHoldFilter(holdFilter);
        return ledger;
    }

    static ClaimStrategy claimStrategy(TaskmeshProperties properties, TmTaskRepository taskRepository,
            TmInFlightRepository inFlightRepository, TransactionTemplate transactionTemplate,
            NodeInfoProvider nodeInfoProvider, RetryPolicy retryPolicy) {
        return claimStrategyUnfiltered(properties, taskRepository, inFlightRepository, transactionTemplate,
                nodeInfoProvider, retryPolicy);
    }

    private static PartitionedTaskLedger claimStrategyUnfiltered(TaskmeshProperties properties,
            TmTaskRepository taskRepository, TmInFlightRepository inFlightRepository,
            TransactionTemplate transactionTemplate, NodeInfoProvider nodeInfoProvider, RetryPolicy retryPolicy) {
        return new PartitionedTaskLedger(taskRepository, inFlightRepository, transactionTemplate, nodeInfoProvider,
                retryPolicy, Duration.ofSeconds(properties.getLeaseSeconds()),
                Duration.ofSeconds(properties.getReclaimSeconds()), Duration.ofSeconds(properties.getAffinitySeconds()),
                Duration.ofSeconds(properties.getClaimTimeoutSeconds()),
                Duration.ofSeconds(properties.getReservationSeconds()));
    }

    static HeartbeatStrategy heartbeatStrategy(WorkloadProfile profile, TaskmeshProperties properties,
            ClaimStrategy claimStrategy, IncidentStore incidentStore) {
        if (profile == WorkloadProfile.BATCH) {
            return new ExplicitHeartbeatStrategy(claimStrategy, incidentStore,
                    Duration.ofMinutes(properties.getMissedHeartbeatMinutes()));
        }
        return new JpaHeartbeatStrategy(claimStrategy);
    }

    static HistoryWriter historyWriter(WorkloadProfile profile, TmHistoryEventRepository historyEventRepository,
            TmAttemptHistoryRepository attemptHistoryRepository) {
        return switch (profile) {
        case BATCH -> new AttemptHistoryWriter(attemptHistoryRepository);
        case HIGH_VOLUME -> new JpaHistoryWriter(historyEventRepository, HistoryLevel.VERBOSE);
        case REACTIVE -> new JpaHistoryWriter(historyEventRepository, HistoryLevel.MINIMAL);
        };
    }

    static BacklogPromoter backlogPromoter(TaskmeshProperties properties, TmTaskRepository taskRepository,
            TmInFlightRepository inFlightRepository, TransactionTemplate transactionTemplate,
            ClaimStrategy claimStrategy, NodeInfoProvider nodeInfoProvider) {
        return backlogPromoter(properties, taskRepository, inFlightRepository, transactionTemplate, claimStrategy,
                nodeInfoProvider, com.palmyralabs.taskmesh.api.PartitionHoldFilter.NONE);
    }

    static BacklogPromoter backlogPromoter(TaskmeshProperties properties, TmTaskRepository taskRepository,
            TmInFlightRepository inFlightRepository, TransactionTemplate transactionTemplate,
            ClaimStrategy claimStrategy, NodeInfoProvider nodeInfoProvider,
            com.palmyralabs.taskmesh.api.PartitionHoldFilter holdFilter) {
        BacklogPromoter promoter = backlogPromoterUnfiltered(properties, taskRepository, inFlightRepository,
                transactionTemplate, claimStrategy, nodeInfoProvider);
        if (promoter instanceof JpaBacklogPromoter throttled) {
            throttled.setPartitionHoldFilter(holdFilter);
        }
        return promoter;
    }

    private static BacklogPromoter backlogPromoterUnfiltered(TaskmeshProperties properties,
            TmTaskRepository taskRepository, TmInFlightRepository inFlightRepository,
            TransactionTemplate transactionTemplate, ClaimStrategy claimStrategy, NodeInfoProvider nodeInfoProvider) {
        return switch (properties.getBacklogPromotion()) {
        case EAGER -> new NoopBacklogPromoter(taskRepository, inFlightRepository, transactionTemplate);
        case THROTTLED -> new JpaBacklogPromoter(taskRepository, inFlightRepository, transactionTemplate,
                (PartitionedTaskLedger) claimStrategy, nodeInfoProvider.nodeId(), properties.getInFlightLowWatermark(),
                properties.getInFlightHighWatermark(), properties.isAdaptiveInFlightWindow(), THROTTLED_TICK_SECONDS,
                Math.max(1, properties.getQueueCapacity() - SchedulingConfig.PRIORITY_QUEUE_CAPACITY));
        };
    }

    static SchedulingConfig schedulingConfig(TaskmeshProperties properties) {
        return SchedulingConfig.builder().workerPoolSize(properties.getWorkerPoolSize())
                .initialPoolSize(properties.getInitialPoolSize()).batchSize(properties.getBatchSize())
                .queryIntervalSeconds(properties.getQueryIntervalSeconds())
                .renewIntervalMillis(properties.renewIntervalMillis())
                .shutdownWaitSeconds(properties.getShutdownWaitSeconds()).queueCapacity(properties.getQueueCapacity())
                .adaptivePolling(properties.isAdaptivePolling()).pollMinMillis(properties.getPollMinMillis())
                .pollMaxMillis(properties.getPollMaxMillis())
                .backlogBatchSize(throttled(properties) ? Integer.MAX_VALUE : properties.getBacklogBatchSize())
                .backlogIntervalSeconds(
                        throttled(properties) ? THROTTLED_TICK_SECONDS : properties.getBacklogIntervalSeconds())
                .build();
    }

    static com.palmyralabs.taskmesh.max.lane.PartitionedLane executionLane(TaskmeshProperties properties,
            ClaimStrategy claimStrategy, NodeInfoProvider nodeInfoProvider) {
        if (properties.getQueueMode() != com.palmyralabs.taskmesh.starter.QueueMode.PARTITIONED) {
            return null;
        }
        long pollMax = properties.getPollMaxMillis() > 0 ? properties.getPollMaxMillis()
                : properties.getQueryIntervalSeconds() * 1000L;
        var partition = properties.getPartition();
        var lane = new com.palmyralabs.taskmesh.max.lane.PartitionedLane((PartitionedTaskLedger) claimStrategy,
                properties.getQueueCapacity(), properties.getWorkerPoolSize(), properties.getPollMinMillis(), pollMax,
                partition.getMinAllotment(), partition.getInitialAllotment(), nodeInfoProvider.nodeId());
        lane.setCycleSeconds(PressureSettings.timerRules(properties).tickSeconds());
        return lane;
    }

    static final int THROTTLED_TICK_SECONDS = 2;

    private static boolean throttled(TaskmeshProperties properties) {
        return properties.getBacklogPromotion() == com.palmyralabs.taskmesh.starter.BacklogPromotion.THROTTLED;
    }
}
