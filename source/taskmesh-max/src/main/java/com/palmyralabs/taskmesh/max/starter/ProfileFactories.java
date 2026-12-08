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
import com.palmyralabs.taskmesh.max.pressure.ChannelSettings;
import com.palmyralabs.taskmesh.max.pressure.ReadingHistorySettings;
import com.palmyralabs.taskmesh.max.pressure.TimerRuleSettings;
import com.palmyralabs.taskmesh.max.repository.TmAttemptHistoryRepository;
import com.palmyralabs.taskmesh.max.repository.TmHistoryEventRepository;
import com.palmyralabs.taskmesh.max.repository.TmInFlightRepository;
import com.palmyralabs.taskmesh.max.repository.TmTaskRepository;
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
        lane.setCycleSeconds(timerRuleSettings(properties).tickSeconds());
        return lane;
    }

    static ReadingHistorySettings readingHistorySettings(TaskmeshProperties properties) {
        var set = properties.getPressure().getReadingHistory();
        var defaults = ReadingHistorySettings.defaults();
        return new ReadingHistorySettings(orDefault(set.getBlockSeconds(), defaults.blockSeconds()),
                orDefault(set.getMinReadingsPerBlock(), defaults.minReadingsPerBlock()),
                orDefault(set.getSlowestReadingsKept(), defaults.slowestReadingsKept()),
                orDefault(set.getBlocksKept(), defaults.blocksKept()),
                orDefault(set.getStaleAfterSeconds(), defaults.staleAfterSeconds()));
    }

    static TimerRuleSettings timerRuleSettings(TaskmeshProperties properties) {
        var set = properties.getPressure().getTimerRules();
        var defaults = TimerRuleSettings.defaults();
        return new TimerRuleSettings(orDefault(set.getTickSeconds(), defaults.tickSeconds()),
                orDefault(set.getSilentAfterSeconds(), defaults.silentAfterSeconds()),
                orDefault(set.getForgetAfterMinutes(), defaults.forgetAfterMinutes()),
                orDefault(set.getFailingShare(), defaults.failingShare()),
                orDefault(set.getFailureCountsAsHighTimes(), defaults.failureCountsAsHighTimes()));
    }

    static ChannelSettings channelSettings(TaskmeshProperties properties) {
        var declared = properties.getPressure().getChannels();
        if (declared.isEmpty()) {
            return ChannelSettings.defaults();
        }
        java.util.Map<Integer, ChannelSettings.Channel> channels = new java.util.TreeMap<>();
        declared.forEach((number, channel) -> {
            if (channel.getBand() == null || channel.getBand().isBlank()) {
                throw new IllegalArgumentException(
                        "taskmesh.pressure.channels." + number + ".band is required (low-high)");
            }
            var scope = ChannelSettings.Scope.valueOf((channel.getScope() == null ? "PARTITION" : channel.getScope())
                    .trim().toUpperCase(java.util.Locale.ROOT));
            channels.put(number, new ChannelSettings.Channel(scope,
                    com.palmyralabs.taskmesh.api.PressureBand.parse(channel.getBand())));
        });
        return new ChannelSettings(channels);
    }

    private static int orDefault(Integer set, int defaultValue) {
        return set == null ? defaultValue : set;
    }

    private static double orDefault(Double set, double defaultValue) {
        return set == null ? defaultValue : set;
    }

    static com.palmyralabs.taskmesh.max.pressure.PressureModel pressureModel() {
        return new com.palmyralabs.taskmesh.max.pressure.CurvedPressureModel();
    }

    static final int THROTTLED_TICK_SECONDS = 2;

    private static boolean throttled(TaskmeshProperties properties) {
        return properties.getBacklogPromotion() == com.palmyralabs.taskmesh.starter.BacklogPromotion.THROTTLED;
    }
}
