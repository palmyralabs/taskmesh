package com.palmyralabs.taskmesh.exception;

public class TaskInterruptedException extends RuntimeException {

    private final boolean yield;

    public TaskInterruptedException(String message, boolean yield) {
        super(message);
        this.yield = yield;
    }

    public boolean isYield() {
        return yield;
    }
}
