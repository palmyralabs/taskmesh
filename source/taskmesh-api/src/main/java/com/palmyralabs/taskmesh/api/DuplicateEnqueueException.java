/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public class DuplicateEnqueueException extends RuntimeException {

    private final transient TaskRef taskRef;

    public DuplicateEnqueueException(TaskRef taskRef, Throwable cause) {
        super("Lost a concurrent enqueue race for " + taskRef + " — the other caller's rows stand", cause);
        this.taskRef = taskRef;
    }

    public TaskRef taskRef() {
        return taskRef;
    }
}
