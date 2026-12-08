package com.palmyralabs.taskmesh.api;

public interface PayloadStore extends PayloadProvider {

    void store(TaskRef taskRef, Object payload);
}
