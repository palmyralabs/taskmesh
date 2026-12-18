/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.Incident;
import com.palmyralabs.taskmesh.api.IncidentStore;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.TaskRef;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class ExplicitHeartbeatStrategy implements HeartbeatStrategy {

    private final ClaimStrategy claimStrategy;
    private final IncidentStore incidentStore;
    private final Duration missedHeartbeatThreshold;

    private final ConcurrentMap<TaskRef, Instant> lastCheckpoint = new ConcurrentHashMap<>();

    public ExplicitHeartbeatStrategy(ClaimStrategy claimStrategy, IncidentStore incidentStore,
            Duration missedHeartbeatThreshold) {
        this.claimStrategy = claimStrategy;
        this.incidentStore = incidentStore;
        this.missedHeartbeatThreshold = missedHeartbeatThreshold;
    }

    @Override
    public RenewOutcome onCheckpoint(TaskRef taskRef) {
        Instant now = Instant.now();
        Instant previous = lastCheckpoint.put(taskRef, now);
        if (previous != null) {
            Duration gap = Duration.between(previous, now);
            if (gap.compareTo(missedHeartbeatThreshold) > 0) {
                incidentStore.open(new Incident(taskRef, "MISSED_HEARTBEAT",
                        "No checkpoint for " + gap + " (threshold " + missedHeartbeatThreshold + ")", now));
            }
        }

        RenewOutcome outcome = claimStrategy.renew(taskRef);
        if (outcome == RenewOutcome.LOST) {
            lastCheckpoint.remove(taskRef);
        }
        return outcome;
    }
}
