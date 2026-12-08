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
