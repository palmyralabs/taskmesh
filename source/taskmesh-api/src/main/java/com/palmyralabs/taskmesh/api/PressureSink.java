/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

@FunctionalInterface
public interface PressureSink {

    PressureSink NONE = (task, channel, partitionKey, type, value) -> {
    };

    void record(TaskRef task, int channel, String partitionKey, ReadingType type, int value);

    default PressureController bind(TaskRef task, int channel, String partitionKey) {
        if (this == NONE) {
            return PressureController.NONE;
        }
        PressureSink sink = this;
        return new PressureController() {
            @Override
            public void feedback(int value) {
                sink.record(task, channel, partitionKey, ReadingType.SUCCESS, value);
            }

            @Override
            public void error(int value) {
                sink.record(task, channel, partitionKey, ReadingType.ERROR, value);
            }

            @Override
            public void failure(int value) {
                sink.record(task, channel, partitionKey, ReadingType.FAILURE, value);
            }
        };
    }
}
