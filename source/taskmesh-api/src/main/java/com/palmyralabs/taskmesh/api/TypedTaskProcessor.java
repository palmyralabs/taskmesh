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
