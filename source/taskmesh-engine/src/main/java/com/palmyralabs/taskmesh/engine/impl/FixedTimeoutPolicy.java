/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.TimeoutPolicy;

import java.time.Duration;
import java.util.Map;

public class FixedTimeoutPolicy implements TimeoutPolicy {

    private final Duration defaultTimeout;
    private final Map<String, Duration> overrides;

    public FixedTimeoutPolicy(Duration defaultTimeout) {
        this(defaultTimeout, Map.of());
    }

    public FixedTimeoutPolicy(Duration defaultTimeout, Map<String, Duration> overrides) {
        this.defaultTimeout = defaultTimeout;
        this.overrides = overrides;
    }

    @Override
    public Duration timeoutFor(String taskType) {
        return overrides.getOrDefault(taskType, defaultTimeout);
    }
}
