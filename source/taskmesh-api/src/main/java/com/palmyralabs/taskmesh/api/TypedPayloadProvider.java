package com.palmyralabs.taskmesh.api;

public abstract class TypedPayloadProvider<T> implements PayloadProvider {

    protected abstract T loadTyped(TaskRef taskRef) throws Exception;

    @Override
    public final Object load(TaskRef taskRef) throws Exception {
        return loadTyped(taskRef);
    }
}
