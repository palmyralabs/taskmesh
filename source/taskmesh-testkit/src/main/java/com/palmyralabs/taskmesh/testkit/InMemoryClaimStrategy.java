/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.ClaimOutcome;
import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.ReleaseOutcome;
import com.palmyralabs.taskmesh.api.ReleaseRequest;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.RetryPolicy;
import com.palmyralabs.taskmesh.api.TaskRef;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class InMemoryClaimStrategy implements ClaimStrategy {

    private final InMemoryTaskStore store;
    private final NodeInfoProvider nodeInfoProvider;
    private final RetryPolicy retryPolicy;

    @Override
    public ClaimOutcome claim(TaskRef taskRef) {
        return store.claim(taskRef, nodeInfoProvider.nodeId(), retryPolicy);
    }

    @Override
    public RenewOutcome renew(TaskRef taskRef) {
        return store.renew(taskRef, nodeInfoProvider.nodeId());
    }

    @Override
    public ReleaseOutcome release(TaskRef taskRef, ReleaseRequest request) {
        return store.release(taskRef, nodeInfoProvider.nodeId(), request, retryPolicy);
    }
}
