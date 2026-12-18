/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.AttemptCounters;
import com.palmyralabs.taskmesh.api.TaskLedger;
import com.palmyralabs.taskmesh.api.TaskRef;
import lombok.RequiredArgsConstructor;

import java.time.Instant;
import java.util.List;

@RequiredArgsConstructor
public class InMemoryTaskLedger implements TaskLedger {

    private final InMemoryTaskStore store;

    @Override
    public List<TaskRef> pullPending(Instant now, int limit) {
        return store.findClaimable(now, limit);
    }

    @Override
    public void enqueue(TaskRef taskRef) {
        store.enqueue(taskRef);
    }

    @Override
    public void rerun(TaskRef taskRef) {
        store.rerun(taskRef);
    }

    @Override
    public AttemptCounters counters(TaskRef taskRef) {
        return store.counters(taskRef);
    }
}
