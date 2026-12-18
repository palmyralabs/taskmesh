/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.ProgressReporter;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.TASK)
class DefaultProgressReporter implements ProgressReporter {

    private final DefaultTaskContext ctx;

    DefaultProgressReporter(DefaultTaskContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void report(long itemsProcessed, long itemsFailed) {
        log.debug("{} progress: processed={} failed={}", ctx.taskRef(), itemsProcessed, itemsFailed);
    }

    @Override
    public void heartbeat() {
        ctx.checkpoint();
    }
}
