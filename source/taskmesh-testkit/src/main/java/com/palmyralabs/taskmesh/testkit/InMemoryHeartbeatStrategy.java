package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.ClaimStrategy;
import com.palmyralabs.taskmesh.api.HeartbeatStrategy;
import com.palmyralabs.taskmesh.api.RenewOutcome;
import com.palmyralabs.taskmesh.api.TaskRef;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class InMemoryHeartbeatStrategy implements HeartbeatStrategy {

    private final ClaimStrategy claimStrategy;

    @Override
    public RenewOutcome onCheckpoint(TaskRef taskRef) {
        return claimStrategy.renew(taskRef);
    }
}
