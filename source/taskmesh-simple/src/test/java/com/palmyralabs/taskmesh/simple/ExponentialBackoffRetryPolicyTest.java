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
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ExponentialBackoffRetryPolicyTest {

    @Test
    void noJitterIsDeterministic() {
        var policy = new ExponentialBackoffRetryPolicy(5, Duration.ofMinutes(2), Duration.ofHours(1), Jitter.NONE);

        Instant before = Instant.now();
        Instant next = policy.nextRetryAt(3);
        Instant after = Instant.now();

        assertThat(next).isBetween(before.plus(Duration.ofMinutes(8)), after.plus(Duration.ofMinutes(8)));
    }

    @Test
    void fullJitterStaysWithinZeroToDelay() {
        var policy = new ExponentialBackoffRetryPolicy(5, Duration.ofMinutes(2), Duration.ofHours(1), Jitter.FULL);

        Instant now = Instant.now();
        for (int i = 0; i < 50; i++) {
            Instant next = policy.nextRetryAt(3);
            assertThat(next).isAfterOrEqualTo(now.minusSeconds(1));
            assertThat(next).isBefore(now.plus(Duration.ofMinutes(8)).plusSeconds(1));
        }
    }

    @Test
    void equalJitterStaysWithinHalfToFullDelay() {
        var policy = new ExponentialBackoffRetryPolicy(5, Duration.ofMinutes(2), Duration.ofHours(1), Jitter.EQUAL);

        Instant now = Instant.now();
        for (int i = 0; i < 50; i++) {
            Instant next = policy.nextRetryAt(3);
            assertThat(next).isAfterOrEqualTo(now.plus(Duration.ofMinutes(4)).minusSeconds(1));
            assertThat(next).isBefore(now.plus(Duration.ofMinutes(8)).plusSeconds(1));
        }
    }

    @Test
    void capIsAppliedBeforeJitter() {
        var policy = new ExponentialBackoffRetryPolicy(10, Duration.ofMinutes(2), Duration.ofMinutes(5), Jitter.FULL);

        Instant now = Instant.now();
        Instant next = policy.nextRetryAt(10);
        assertThat(next).isBefore(now.plus(Duration.ofMinutes(5)).plusSeconds(1));
    }
}
