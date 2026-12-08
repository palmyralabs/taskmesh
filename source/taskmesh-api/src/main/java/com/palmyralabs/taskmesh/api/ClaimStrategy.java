package com.palmyralabs.taskmesh.api;

public interface ClaimStrategy {

    ClaimOutcome claim(TaskRef taskRef);

    RenewOutcome renew(TaskRef taskRef);

    ReleaseOutcome release(TaskRef taskRef, ReleaseRequest request);
}
