/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TransactionRunner;

class DefaultTaskContextRenewalTest {

    private static final class CountingHeartbeat implements HeartbeatStrategy {
        final AtomicInteger renewals = new AtomicInteger();
        volatile RenewOutcome outcome = RenewOutcome.RENEWED;

        @Override
        public RenewOutcome onCheckpoint(TaskRef taskRef) {
            renewals.incrementAndGet();
            return outcome;
        }
    }

    private static final PauseController NEVER_PAUSED = new PauseController() {
        @Override
        public boolean isPauseRequested() {
            return false;
        }

        @Override
        public void requestPause() {
        }

        @Override
        public void resume() {
        }
    };

    private final CountingHeartbeat heartbeat = new CountingHeartbeat();

    private DefaultTaskContext context(long renewIntervalMillis) {
        return new DefaultTaskContext(new TaskRef("T", "t-1", "p"), new AttemptCounters(1, 0), ref -> null, heartbeat,
                NEVER_PAUSED, () -> false, TransactionRunner.DIRECT, renewIntervalMillis);
    }

    @Test
    void checkpointsInsideTheIntervalDoNotRenew() {
        DefaultTaskContext ctx = context(60_000);
        for (int i = 0; i < 20; i++) {
            ctx.checkpoint();
        }
        assertEquals(0, heartbeat.renewals.get());
        assertTrue(ctx.isOwnershipValid());
    }

    @Test
    void aCheckpointAfterTheIntervalRenewsOnceThenWaitsAgain() throws InterruptedException {
        DefaultTaskContext ctx = context(50);
        ctx.checkpoint();
        assertEquals(0, heartbeat.renewals.get());
        Thread.sleep(80);
        ctx.checkpoint();
        ctx.checkpoint();
        assertEquals(1, heartbeat.renewals.get());
    }

    @Test
    void zeroIntervalRenewsOnEveryCheckpoint() {
        DefaultTaskContext ctx = context(0);
        for (int i = 0; i < 5; i++) {
            ctx.checkpoint();
        }
        assertEquals(5, heartbeat.renewals.get());
    }

    @Test
    void aLostLeaseIsStillDetectedAtTheNextRenewal() throws InterruptedException {
        DefaultTaskContext ctx = context(50);
        heartbeat.outcome = RenewOutcome.LOST;
        Thread.sleep(80);
        ctx.checkpoint();
        assertFalse(ctx.isOwnershipValid());
    }
}
