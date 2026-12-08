package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.ProgressReporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class DefaultProgressReporter implements ProgressReporter {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultProgressReporter.class);

    private final DefaultTaskContext ctx;

    DefaultProgressReporter(DefaultTaskContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void report(long itemsProcessed, long itemsFailed) {
        LOG.debug("{} progress: processed={} failed={}", ctx.taskRef(), itemsProcessed, itemsFailed);
    }

    @Override
    public void heartbeat() {
        ctx.checkpoint();
    }
}
