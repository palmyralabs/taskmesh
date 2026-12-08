package com.palmyralabs.taskmesh.api;

public record TaskRef(String taskType, String taskId, String partitionKey) {

    public TaskRef(String taskType, String taskId) {
        this(taskType, taskId, null);
    }
}
