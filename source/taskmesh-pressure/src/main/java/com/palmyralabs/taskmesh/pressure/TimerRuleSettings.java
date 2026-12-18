/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.concurrent.TimeUnit;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;

public record TimerRuleSettings(int tickSeconds, int silentAfterSeconds, int forgetAfterMinutes, double failingShare,
        int failureCountsAsHighTimes) {

    public static final int DEFAULT_TICK_SECONDS = 1;
    public static final int DEFAULT_SILENT_AFTER_SECONDS = 30;
    public static final int DEFAULT_FORGET_AFTER_MINUTES = 15;
    public static final double DEFAULT_FAILING_SHARE = 0.10;
    public static final int DEFAULT_FAILURE_COUNTS_AS_HIGH_TIMES = 4;

    long silentAfterNanos() {
        return TimeUnit.SECONDS.toNanos(silentAfterSeconds);
    }

    long forgetAfterNanos() {
        return TimeUnit.MINUTES.toNanos(forgetAfterMinutes);
    }

    int failureFloor(PressureBand band) {
        return (int) Math.min(Integer.MAX_VALUE, (long) failureCountsAsHighTimes * band.high());
    }

    boolean isFailing(PressureBlock block) {
        return block.failures() > 0 && block.failures() >= failingShare * block.readings();
    }

    public static TimerRuleSettings defaults() {
        return new TimerRuleSettings(DEFAULT_TICK_SECONDS, DEFAULT_SILENT_AFTER_SECONDS, DEFAULT_FORGET_AFTER_MINUTES,
                DEFAULT_FAILING_SHARE, DEFAULT_FAILURE_COUNTS_AS_HIGH_TIMES);
    }
}
