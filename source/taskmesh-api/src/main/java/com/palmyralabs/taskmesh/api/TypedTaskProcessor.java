/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public abstract class TypedTaskProcessor<T> implements TaskProcessor {

    protected abstract Class<T> payloadType();

    protected abstract void process(TaskContext ctx, T payload) throws Exception;

    protected void onStart(TaskContext ctx, T payload) {
    }

    protected void onTerminal(TerminalContext ctx, T payload) {
    }

    @Override
    public final void process(TaskContext ctx) throws Exception {
        Object payload = ctx.payload();
        if (!payloadType().isInstance(payload)) {
            throw new IllegalStateException(
                    "Task type '" + taskType() + "' expected payload of type " + payloadType().getName() + " but got "
                            + (payload == null ? "null" : payload.getClass().getName()));
        }
        process(ctx, payloadType().cast(payload));
    }

    @Override
    public final void onStart(TaskContext ctx) {
        Object payload = ctx.payload();
        if (!payloadType().isInstance(payload)) {
            throw new IllegalStateException(
                    "Task type '" + taskType() + "' expected payload of type " + payloadType().getName() + " but got "
                            + (payload == null ? "null" : payload.getClass().getName()));
        }
        onStart(ctx, payloadType().cast(payload));
    }

    @Override
    public final void onTerminal(TerminalContext ctx) {
        Object payload = ctx.payload();
        if (payload != null && !payloadType().isInstance(payload)) {
            throw new IllegalStateException("Task type '" + taskType() + "' expected terminal payload of type "
                    + payloadType().getName() + " but got " + payload.getClass().getName());
        }
        onTerminal(ctx, payloadType().cast(payload));
    }
}
