/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;

public final class RateLimitedLog {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
    private static final long NOT_DUE = -1;
    private static final String REPEATS = "the message above occurred {} more times since it was last logged";

    private final Logger log;
    private final long intervalNanos;
    private final AtomicLong nextDueAt;
    private final AtomicLong heldBack = new AtomicLong();

    public RateLimitedLog(Logger log) {
        this(log, ONE_MINUTE);
    }

    public RateLimitedLog(Logger log, Duration interval) {
        this.log = log;
        this.intervalNanos = interval.toNanos();
        this.nextDueAt = new AtomicLong(System.nanoTime());
    }

    public void warn(String message, Object... arguments) {
        long repeats = repeatsIfDue();
        if (repeats == NOT_DUE) {
            return;
        }
        log.warn(message, arguments);
        if (repeats > 0) {
            log.warn(REPEATS, repeats);
        }
    }

    public void error(String message, Object... arguments) {
        long repeats = repeatsIfDue();
        if (repeats == NOT_DUE) {
            return;
        }
        log.error(message, arguments);
        if (repeats > 0) {
            log.error(REPEATS, repeats);
        }
    }

    private long repeatsIfDue() {
        if (!takeTurn()) {
            heldBack.incrementAndGet();
            return NOT_DUE;
        }
        return heldBack.getAndSet(0);
    }

    private boolean takeTurn() {
        long now = System.nanoTime();
        long due = nextDueAt.get();
        return now - due >= 0 && nextDueAt.compareAndSet(due, now + intervalNanos);
    }
}
