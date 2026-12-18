/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.starter;

import com.palmyralabs.taskmesh.api.MetricsReporter;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;

@Slf4j(topic = TaskmeshLoggers.TASK)
public class Slf4jMetricsReporter implements MetricsReporter {

    @Override
    public void taskClaimed(String taskType) {
        log.debug("{} claimed", taskType);
    }

    @Override
    public void taskCompleted(String taskType, Duration duration) {
        log.debug("{} completed in {}", taskType, duration);
    }

    @Override
    public void taskRetried(String taskType, String reasonCode) {
        log.debug("{} retried, reason {}", taskType, reasonCode);
    }

    @Override
    public void taskFailed(String taskType, String reasonCode) {
        log.debug("{} failed terminally, reason {}", taskType, reasonCode);
    }

    @Override
    public void taskYielded(String taskType, String reason) {
        log.debug("{} yielded, no retry charged: {}", taskType, reason);
    }
}
