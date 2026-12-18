/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.ErrorLogger;
import com.palmyralabs.taskmesh.api.ProgressReporter;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskRef;

public class FakeTaskContext implements TaskContext {

    private final TaskRef taskRef;
    private final int attemptCount;
    private final int retryCount;
    private final Object payload;
    private final InMemoryProgressReporter progress = new InMemoryProgressReporter();
    private final InMemoryErrorLogger errorLogger = new InMemoryErrorLogger();
    private final Runnable onCheckpoint;

    private volatile boolean ownershipValid = true;
    private volatile boolean pauseRequested = false;
    private volatile boolean shutdownRequested = false;
    private int checkpointCount = 0;

    private FakeTaskContext(Builder builder) {
        this.taskRef = builder.taskRef;
        this.attemptCount = builder.attemptCount;
        this.retryCount = builder.retryCount;
        this.payload = builder.payload;
        this.onCheckpoint = builder.onCheckpoint;
    }

    public static Builder builder(TaskRef taskRef, Object payload) {
        return new Builder(taskRef, payload);
    }

    @Override
    public TaskRef taskRef() {
        return taskRef;
    }

    @Override
    public int attemptCount() {
        return attemptCount;
    }

    @Override
    public int retryCount() {
        return retryCount;
    }

    @Override
    public Object payload() {
        return payload;
    }

    @Override
    public void checkpoint() {
        checkpointCount++;
        if (onCheckpoint != null) {
            onCheckpoint.run();
        }
    }

    @Override
    public boolean isOwnershipValid() {
        return ownershipValid;
    }

    @Override
    public boolean isPauseRequested() {
        return pauseRequested;
    }

    @Override
    public boolean isShutdownRequested() {
        return shutdownRequested;
    }

    @Override
    public ProgressReporter progress() {
        return progress;
    }

    @Override
    public ErrorLogger errorLogger() {
        return errorLogger;
    }

    public void loseOwnership() {
        ownershipValid = false;
    }

    public void requestPause() {
        pauseRequested = true;
    }

    public void requestShutdown() {
        shutdownRequested = true;
    }

    public int checkpointCount() {
        return checkpointCount;
    }

    public InMemoryProgressReporter progressReporter() {
        return progress;
    }

    public InMemoryErrorLogger errorLoggerRecorder() {
        return errorLogger;
    }

    public static class Builder {
        private final TaskRef taskRef;
        private final Object payload;
        private int attemptCount = 1;
        private int retryCount = 0;
        private Runnable onCheckpoint;

        private Builder(TaskRef taskRef, Object payload) {
            this.taskRef = taskRef;
            this.payload = payload;
        }

        public Builder attemptCount(int attemptCount) {
            this.attemptCount = attemptCount;
            return this;
        }

        public Builder retryCount(int retryCount) {
            this.retryCount = retryCount;
            return this;
        }

        public Builder onCheckpoint(Runnable onCheckpoint) {
            this.onCheckpoint = onCheckpoint;
            return this;
        }

        public FakeTaskContext build() {
            return new FakeTaskContext(this);
        }
    }
}
