package com.palmyralabs.taskmesh.api;

public record AttemptCounters(int attemptCount, int retryCount) {

    public static final AttemptCounters NONE = new AttemptCounters(0, 0);
}
