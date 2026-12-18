/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.RetryPolicy;
import lombok.RequiredArgsConstructor;

import java.time.Duration;
import java.time.Instant;

@RequiredArgsConstructor
public class FixedDelayRetryPolicy implements RetryPolicy {

    private final int maxRetries;
    private final Duration delay;

    @Override
    public int maxRetries() {
        return maxRetries;
    }

    @Override
    public Instant nextRetryAt(int retryCount) {
        return Instant.now().plus(delay);
    }
}
