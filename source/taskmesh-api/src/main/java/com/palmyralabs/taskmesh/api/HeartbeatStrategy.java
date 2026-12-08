package com.palmyralabs.taskmesh.api;

public interface HeartbeatStrategy {

    RenewOutcome onCheckpoint(TaskRef taskRef);
}
