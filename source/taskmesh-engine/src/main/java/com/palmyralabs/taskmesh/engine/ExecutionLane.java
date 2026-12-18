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
import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.palmyralabs.taskmesh.api.TaskRef;

public interface ExecutionLane {

    BlockingQueue<Runnable> workQueue();

    boolean offer(TaskRef taskRef, Runnable dispatch);

    boolean acceptsDirectPush();

    long poll(Instant now, Predicate<TaskRef> submit);

    default long poll(Instant now, Predicate<TaskRef> submit, Consumer<TaskRef> dropped) {
        return poll(now, submit);
    }

    void clear(Consumer<TaskRef> dropped);
}
