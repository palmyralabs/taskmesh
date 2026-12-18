/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.api.Jitter;
import com.palmyralabs.taskmesh.api.RetryPolicy;

import java.time.Duration;
import java.time.Instant;
import java.util.Random;

public class ExponentialBackoffRetryPolicy implements RetryPolicy {

    private final int maxRetries;
    private final Duration base;
    private final Duration cap;
    private final Jitter jitter;
    private final Random random;

    public ExponentialBackoffRetryPolicy(int maxRetries, Duration base, Duration cap) {
        this(maxRetries, base, cap, Jitter.NONE);
    }

    public ExponentialBackoffRetryPolicy(int maxRetries, Duration base, Duration cap, Jitter jitter) {
        this(maxRetries, base, cap, jitter, new Random());
    }

    ExponentialBackoffRetryPolicy(int maxRetries, Duration base, Duration cap, Jitter jitter, Random random) {
        this.maxRetries = maxRetries;
        this.base = base;
        this.cap = cap;
        this.jitter = jitter;
        this.random = random;
    }

    @Override
    public int maxRetries() {
        return maxRetries;
    }

    @Override
    public Instant nextRetryAt(int retryCount) {
        long factor = 1L << Math.min(Math.max(retryCount, 1) - 1, 32);
        Duration delay = base.multipliedBy(factor);
        if (delay.compareTo(cap) > 0) {
            delay = cap;
        }
        return Instant.now().plus(applyJitter(delay));
    }

    private Duration applyJitter(Duration delay) {
        return switch (jitter) {
        case NONE -> delay;
        case FULL -> Duration.ofMillis(randomMillis(delay.toMillis()));
        case EQUAL -> {
            long half = delay.toMillis() / 2;
            yield Duration.ofMillis(half + randomMillis(half));
        }
        };
    }

    private long randomMillis(long boundMillis) {
        return boundMillis <= 0 ? 0 : (long) (random.nextDouble() * boundMillis);
    }
}
