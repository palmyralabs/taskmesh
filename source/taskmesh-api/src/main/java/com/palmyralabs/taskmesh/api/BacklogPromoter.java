package com.palmyralabs.taskmesh.api;

import java.time.Instant;

public interface BacklogPromoter {

    void onEnqueue(TaskRef taskRef, String nodeId);

    default void onPriorityEnqueue(TaskRef taskRef, String nodeId) {
        onEnqueue(taskRef, nodeId);
    }

    int promote(String taskType, Instant now, int limit);
}
