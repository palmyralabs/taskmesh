package com.palmyralabs.taskmesh.api;

import java.time.Instant;
import java.util.List;

public interface TaskLedger {

    List<TaskRef> pullPending(Instant now, int limit);

    void enqueue(TaskRef taskRef);

    AttemptCounters counters(TaskRef taskRef);

    void rerun(TaskRef taskRef);
}
