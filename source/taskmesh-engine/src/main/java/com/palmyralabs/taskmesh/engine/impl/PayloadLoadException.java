package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.TaskRef;

public class PayloadLoadException extends RuntimeException {

    public PayloadLoadException(TaskRef taskRef, Throwable cause) {
        super("Failed to load payload for " + taskRef, cause);
    }
}
