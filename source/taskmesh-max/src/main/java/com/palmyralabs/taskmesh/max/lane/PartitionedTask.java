package com.palmyralabs.taskmesh.max.lane;

import com.palmyralabs.taskmesh.api.TaskRef;

final class PartitionedTask implements Runnable {

    static final String NO_PARTITION = "";

    private final TaskRef taskRef;
    private final Runnable body;

    PartitionedTask(TaskRef taskRef, Runnable body) {
        this.taskRef = taskRef;
        this.body = body;
    }

    TaskRef taskRef() {
        return taskRef;
    }

    String partitionKey() {
        String key = taskRef.partitionKey();
        return key == null ? NO_PARTITION : key;
    }

    @Override
    public void run() {
        body.run();
    }

    @Override
    public String toString() {
        return "PartitionedTask[" + taskRef + "]";
    }
}
