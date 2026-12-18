/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.ProgressReporter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InMemoryProgressReporter implements ProgressReporter {

    public record ProgressReport(long itemsProcessed, long itemsFailed) {
    }

    private final List<ProgressReport> reports = new ArrayList<>();
    private int heartbeatCount = 0;

    @Override
    public void report(long itemsProcessed, long itemsFailed) {
        reports.add(new ProgressReport(itemsProcessed, itemsFailed));
    }

    @Override
    public void heartbeat() {
        heartbeatCount++;
    }

    public List<ProgressReport> reports() {
        return Collections.unmodifiableList(reports);
    }

    public int heartbeatCount() {
        return heartbeatCount;
    }
}
