package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TerminalContext;
import com.palmyralabs.taskmesh.api.TerminalOutcome;

import java.time.Instant;

record DefaultTerminalContext(TaskRef taskRef, AttemptCounters counters, Object payload, TerminalOutcome outcome,
        String reasonCode, String errorSummary, String nodeId, Instant terminalAt) implements TerminalContext {

    @Override
    public int attemptCount() {
        return counters.attemptCount();
    }

    @Override
    public int retryCount() {
        return counters.retryCount();
    }
}
