/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.max.pressure;

public record PressureSnapshot(int channel, String partitionKey, String scope, String state, int bandLow, int bandHigh,
        double target, double newest, double failureShare, int newestErrors, long readings, long blocks,
        int openReadings, long lastReadingAgoMillis, int allotment, int active, double meanRunning, int pool,
        int lastStep, String lastReason, long lastStepAgoMillis, double lastShare, double tail, double p95,
        double rawMean, java.util.Map<String, Integer> steps, String usageMode, double usageScore, String usageMembers,
        double usageL0, String usageL0Source, int liveNodes) {
}
