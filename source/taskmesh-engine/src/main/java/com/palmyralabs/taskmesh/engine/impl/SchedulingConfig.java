/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SchedulingConfig {

    @Builder.Default
    private int workerPoolSize = 8;

    @Builder.Default
    private int initialPoolSize = 0;

    @Builder.Default
    private int queueCapacity = 100;

    @Builder.Default
    private long renewIntervalMillis = 0;

    @Builder.Default
    private int batchSize = 50;

    @Builder.Default
    private int queryIntervalSeconds = 5;

    @Builder.Default
    private boolean adaptivePolling = true;

    @Builder.Default
    private long pollMinMillis = 50;

    @Builder.Default
    private long pollMaxMillis = 0;

    @Builder.Default
    private double pollTargetDrainFraction = 0.5;

    @Builder.Default
    private int safetyNetPollSeconds = 30;

    @Builder.Default
    private int shutdownWaitSeconds = 60;

    @Builder.Default
    private int backlogBatchSize = 50;

    @Builder.Default
    private int backlogIntervalSeconds = 5;

    public static final int PRIORITY_QUEUE_CAPACITY = 5;

    public static final int PRIORITY_POOL_SIZE = 4;

    @Builder.Default
    private long priorityOfferTimeoutMillis = 2000;
}
