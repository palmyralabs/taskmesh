/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max.lane;

import com.palmyralabs.taskmesh.api.TaskRef;

final class PartitionedTask implements Runnable {

    static final String NO_PARTITION = "";

    private final TaskRef taskRef;
    private final Runnable body;

    PartitionedTask(TaskRef taskRef, Runnable body) {
        this.taskRef = taskRef;
        this.body = body;
    }

    TaskRef taskRef() {
        return taskRef;
    }

    String partitionKey() {
        String key = taskRef.partitionKey();
        return key == null ? NO_PARTITION : key;
    }

    @Override
    public void run() {
        body.run();
    }

    @Override
    public String toString() {
        return "PartitionedTask[" + taskRef + "]";
    }
}
