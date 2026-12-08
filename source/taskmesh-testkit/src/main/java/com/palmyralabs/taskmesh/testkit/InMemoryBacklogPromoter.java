package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.TaskRef;

import java.time.Instant;

public class InMemoryBacklogPromoter implements BacklogPromoter {

    @Override
    public void onEnqueue(TaskRef taskRef, String nodeId) {
    }

    @Override
    public int promote(String taskType, Instant now, int limit) {
        return 0;
    }
}
