/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.starter;

import com.palmyralabs.taskmesh.api.Jitter;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "taskmesh")
public class TaskmeshProperties {

    private WorkloadProfile profile = WorkloadProfile.HIGH_VOLUME;

    private long leaseSeconds = 300;

    private long renewIntervalSeconds = -1;

    public long renewIntervalMillis() {
        long seconds = renewIntervalSeconds < 0 ? leaseSeconds / 2 : renewIntervalSeconds;
        if (seconds >= leaseSeconds) {
            throw new IllegalStateException(
                    "taskmesh.renew-interval-seconds (" + seconds + ") must be below taskmesh.lease-seconds ("
                            + leaseSeconds + "), or a running task would let its own lease expire");
        }
        return seconds * 1000L;
    }

    private long reclaimSeconds = 60;
    private long affinitySeconds = 150;
    private long claimTimeoutSeconds = 300;
    private long reservationSeconds = 60;
    private int shutdownWaitSeconds = 60;
    private int maxRetries = 10;
    private long backoffBaseMinutes = 2;
    private long backoffCapMinutes = 60;
    private Jitter backoffJitter = Jitter.NONE;

    private int workerPoolSize = 8;

    private int initialPoolSize = 2;

    private int batchSize = 500;
    private int queryIntervalSeconds = 10;

    private int queueCapacity = 100;

    private boolean adaptivePolling = true;

    private long pollMinMillis = 50;

    private long pollMaxMillis = 0;

    private BacklogPromotion backlogPromotion = BacklogPromotion.EAGER;

    private QueueMode queueMode = QueueMode.FIFO;

    private Partition partition = new Partition();

    @Getter
    @Setter
    public static class Partition {
        private int minAllotment = 2;

        private int initialAllotment = 4;
    }

    private Pressure pressure = new Pressure();

    @Getter
    @Setter
    public static class Pressure {
        private ReadingHistory readingHistory = new ReadingHistory();
        private TimerRules timerRules = new TimerRules();
        private java.util.Map<Integer, Channel> channels = new java.util.TreeMap<>();
        private String courtesySchedule = "";
        private String courtesyZone = "";
    }

    @Getter
    @Setter
    public static class ReadingHistory {
        private Integer blockSeconds;
        private Integer minReadingsPerBlock;
        private Integer slowestReadingsKept;
        private Integer blocksKept;
        private Integer staleAfterSeconds;
    }

    @Getter
    @Setter
    public static class TimerRules {
        private Integer tickSeconds;
        private Integer silentAfterSeconds;
        private Integer forgetAfterMinutes;
        private Double failingShare;
        private Integer failureCountsAsHighTimes;
    }

    @Getter
    @Setter
    public static class Channel {
        private String scope = "PARTITION";
        private String band;
    }

    private int inFlightLowWatermark = 1500;
    private int inFlightHighWatermark = 3000;

    private boolean adaptiveInFlightWindow = true;

    private int backlogBatchSize = 1500;
    private int backlogIntervalSeconds = 5;

    private long missedHeartbeatMinutes = 10;

    private String nodeId = "";

    private boolean enabled = true;
}
