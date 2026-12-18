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
