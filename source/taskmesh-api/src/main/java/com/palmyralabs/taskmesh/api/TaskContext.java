/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public interface TaskContext extends TaskInfo {

    void checkpoint();

    boolean isOwnershipValid();

    boolean isPauseRequested();

    boolean isShutdownRequested();

    ProgressReporter progress();

    ErrorLogger errorLogger();

    default PressureController pressure(int channel) {
        return PressureController.NONE;
    }

    default PressureController pressure(int channel, String partitionKey) {
        return PressureController.NONE;
    }
}
