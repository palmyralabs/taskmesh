/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.ErrorLogger;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.PayloadProvider;
import com.palmyralabs.taskmesh.api.ProgressReporter;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.TaskContext;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TransactionRunner;
import com.palmyralabs.taskmesh.exception.NonRetryableException;

import java.util.function.BooleanSupplier;

class DefaultTaskContext implements TaskContext {

    private final TaskRef taskRef;
    private final AttemptCounters counters;
    private final PayloadProvider payloadProvider;
    private final HeartbeatStrategy heartbeatStrategy;
    private final TransactionRunner transactionRunner;
    private final PauseController pauseController;
    private final BooleanSupplier shutdownRequested;
    private final ProgressReporter progressReporter;
    private final ErrorLogger errorLogger;

    private volatile com.palmyralabs.taskmesh.api.PressureSink pressureSink = com.palmyralabs.taskmesh.api.PressureSink.NONE;

    private boolean payloadLoaded = false;
    private Object payload;

    private volatile boolean ownershipValid = true;

    private final long renewIntervalNanos;
    private long lastRenewNanos = System.nanoTime();

    DefaultTaskContext(TaskRef taskRef, AttemptCounters counters, PayloadProvider payloadProvider,
            HeartbeatStrategy heartbeatStrategy, PauseController pauseController, BooleanSupplier shutdownRequested,
            TransactionRunner transactionRunner) {
        this(taskRef, counters, payloadProvider, heartbeatStrategy, pauseController, shutdownRequested,
                transactionRunner, 0L);
    }

    DefaultTaskContext(TaskRef taskRef, AttemptCounters counters, PayloadProvider payloadProvider,
            HeartbeatStrategy heartbeatStrategy, PauseController pauseController, BooleanSupplier shutdownRequested,
            TransactionRunner transactionRunner, long renewIntervalMillis) {
        this.renewIntervalNanos = Math.max(0L, renewIntervalMillis) * 1_000_000L;
        this.taskRef = taskRef;
        this.counters = counters;
        this.payloadProvider = payloadProvider;
        this.heartbeatStrategy = heartbeatStrategy;
        this.transactionRunner = transactionRunner;
        this.pauseController = pauseController;
        this.shutdownRequested = shutdownRequested;
        this.progressReporter = new DefaultProgressReporter(this);
        this.errorLogger = new DefaultErrorLogger(taskRef);
    }

    @Override
    public TaskRef taskRef() {
        return taskRef;
    }

    @Override
    public int attemptCount() {
        return counters.attemptCount();
    }

    @Override
    public int retryCount() {
        return counters.retryCount();
    }

    @Override
    public Object payload() {
        if (!payloadLoaded) {
            try {
                payload = payloadProvider.load(taskRef);
            } catch (NonRetryableException e) {
                throw e;
            } catch (Exception e) {
                throw new PayloadLoadException(taskRef, e);
            }
            payloadLoaded = true;
        }
        return payload;
    }

    Object payloadIfLoaded() {
        return payloadLoaded ? payload : null;
    }

    @Override
    public void checkpoint() {
        if (!ownershipValid) {
            return;
        }
        long now = System.nanoTime();
        if (renewIntervalNanos > 0 && now - lastRenewNanos < renewIntervalNanos) {
            return;
        }
        RenewOutcome outcome = transactionRunner.call(() -> heartbeatStrategy.onCheckpoint(taskRef));
        if (outcome == RenewOutcome.LOST) {
            ownershipValid = false;
        } else {
            lastRenewNanos = now;
        }
    }

    @Override
    public boolean isOwnershipValid() {
        return ownershipValid;
    }

    @Override
    public boolean isPauseRequested() {
        return pauseController.isPauseRequested();
    }

    @Override
    public boolean isShutdownRequested() {
        return shutdownRequested.getAsBoolean();
    }

    @Override
    public ProgressReporter progress() {
        return progressReporter;
    }

    @Override
    public ErrorLogger errorLogger() {
        return errorLogger;
    }

    void setPressureSink(com.palmyralabs.taskmesh.api.PressureSink sink) {
        this.pressureSink = sink == null ? com.palmyralabs.taskmesh.api.PressureSink.NONE : sink;
    }

    @Override
    public com.palmyralabs.taskmesh.api.PressureController pressure(int channel) {
        return pressureSink.bind(taskRef, channel, taskRef.partitionKey());
    }

    @Override
    public com.palmyralabs.taskmesh.api.PressureController pressure(int channel, String partitionKey) {
        return pressureSink.bind(taskRef, channel, partitionKey != null ? partitionKey : taskRef.partitionKey());
    }
}
