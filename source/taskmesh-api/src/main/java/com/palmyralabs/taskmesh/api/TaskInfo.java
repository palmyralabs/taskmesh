package com.palmyralabs.taskmesh.api;

public interface TaskInfo {

    TaskRef taskRef();

    int attemptCount();

    int retryCount();

    Object payload();
}
