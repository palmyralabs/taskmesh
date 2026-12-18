/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import java.time.Instant;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.TASK)
class TaskOutcomeLog {

    private final RateLimitedLog claimCheckFailures = new RateLimitedLog(log);
    private final RateLimitedLog holdTimeFailures = new RateLimitedLog(log);
    private final RateLimitedLog priorityLaneFull = new RateLimitedLog(log);

    void failedTerminally(TaskRef taskRef, String reasonCode) {
        log.debug("{} failed terminally, reason {}", taskRef, reasonCode);
    }

    void terminatedAtClaim(TaskRef taskRef, AttemptCounters counters) {
        log.warn("{} failed at claim: no attempts left and no outcome reported (attempt {}, retry {}); "
                + "the node that last ran it stopped or lost its lease", taskRef, counters.attemptCount(),
                counters.retryCount());
    }

    void noProcessor(TaskRef taskRef) {
        log.warn("{} failed: no task processor is registered for task type {}", taskRef, taskRef.taskType());
    }

    void ownershipLost(TaskRef taskRef, String detail) {
        log.warn("{} lost its lease while running; its outcome was not recorded and another node will run it ({})",
                taskRef, detail);
    }

    void yieldRefused(TaskRef taskRef, String reason) {
        log.warn("{} asked to yield ({}) but the engine is neither stopping nor paused; treated as a retry", taskRef,
                reason);
    }

    void claimCheckFailed(TaskRef taskRef, RuntimeException failure) {
        claimCheckFailures.warn("claim check failed for {}; running it", taskRef, failure);
    }

    void holdTimeFailed(TaskRef taskRef, Instant holdUntil, RuntimeException failure) {
        holdTimeFailures.warn("claim check could not give a hold time for {}; holding it until {}", taskRef,
                holdUntil, failure);
    }

    void priorityLaneFull(TaskRef taskRef) {
        priorityLaneFull.warn("priority lane full for {}; it will be picked up by the regular poll", taskRef);
    }

    void enqueueRaceLost(TaskRef taskRef) {
        log.debug("{} was enqueued concurrently by another caller; the other caller's rows stand", taskRef);
    }

    void bulkEnqueueRaceLost(int tasks, String detail) {
        log.debug("bulk enqueue of {} tasks lost a race on {}; enqueuing them one by one", tasks, detail);
    }
}
