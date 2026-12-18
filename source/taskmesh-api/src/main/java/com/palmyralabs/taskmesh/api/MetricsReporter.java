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

public interface MetricsReporter {

    void taskClaimed(String taskType);

    void taskCompleted(String taskType, Duration duration);

    void taskRetried(String taskType, String reasonCode);

    void taskFailed(String taskType, String reasonCode);

    default void taskYielded(String taskType, String reason) {
    }
}
