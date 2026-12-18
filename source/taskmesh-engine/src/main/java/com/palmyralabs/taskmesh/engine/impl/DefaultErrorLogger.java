package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.ErrorLogger;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.TASK)
class DefaultErrorLogger implements ErrorLogger {

    private final TaskRef taskRef;

    DefaultErrorLogger(TaskRef taskRef) {
        this.taskRef = taskRef;
    }

    @Override
    public void log(String itemId, String message) {
        log.warn("{} item={}: {}", taskRef, itemId, message);
    }
}
