package com.palmyralabs.taskmesh.api;

import java.time.Instant;

public interface RetryPolicy {

    int maxRetries();

    Instant nextRetryAt(int retryCount);
}
