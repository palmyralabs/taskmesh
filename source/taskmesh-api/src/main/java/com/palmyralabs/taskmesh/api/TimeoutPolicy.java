package com.palmyralabs.taskmesh.api;

import java.time.Duration;

public interface TimeoutPolicy {

    Duration timeoutFor(String taskType);
}
