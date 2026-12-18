/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.PayloadStore;
import com.palmyralabs.taskmesh.api.TaskRef;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryPayloadStore implements PayloadStore {

    private final Map<TaskRef, Object> payloads = new ConcurrentHashMap<>();

    @Override
    public void store(TaskRef taskRef, Object payload) {
        payloads.put(taskRef, payload);
    }

    @Override
    public Object load(TaskRef taskRef) {
        return payloads.get(taskRef);
    }
}
