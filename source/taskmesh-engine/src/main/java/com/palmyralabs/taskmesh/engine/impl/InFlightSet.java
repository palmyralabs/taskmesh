/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.TaskRef;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

class InFlightSet {

    private final Set<TaskRef> refs = ConcurrentHashMap.newKeySet();

    boolean add(TaskRef taskRef) {
        return refs.add(taskRef);
    }

    void remove(TaskRef taskRef) {
        refs.remove(taskRef);
    }

    boolean contains(TaskRef taskRef) {
        return refs.contains(taskRef);
    }
}
