/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine;

import java.time.Instant;

import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.TaskLedger;
import com.palmyralabs.taskmesh.api.TaskRef;

public abstract class AbstractTaskLedger implements ClaimStrategy, TaskLedger {

    @Override
    public final ReleaseOutcome release(TaskRef taskRef, ReleaseRequest request) {
        releasing(taskRef);
        return switch (request.disposition()) {
        case COMPLETED -> completedRelease(taskRef, request);
        case FAILED_TERMINAL -> failedRelease(taskRef, request);
        case RETRY -> retryRelease(taskRef, request);
        case YIELD -> yieldRelease(taskRef, request.notBefore());
        };
    }

    protected void releasing(TaskRef taskRef) {
    }

    protected abstract ReleaseOutcome completedRelease(TaskRef taskRef, ReleaseRequest request);

    protected abstract ReleaseOutcome failedRelease(TaskRef taskRef, ReleaseRequest request);

    protected abstract ReleaseOutcome retryRelease(TaskRef taskRef, ReleaseRequest request);

    protected abstract ReleaseOutcome yieldRelease(TaskRef taskRef, Instant claimableAt);
}
