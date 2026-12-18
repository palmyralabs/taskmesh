/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.pressure;

import java.util.function.LongToDoubleFunction;

import com.palmyralabs.taskmesh.api.ReadingType;

public interface ReadingTracker {

    ReadingTracker NONE = new ReadingTracker() {

        @Override
        public boolean recordUnlessRetired(ReadingType type, int value, int failureFloor, long now) {
            return true;
        }

        @Override
        public BlockReadings closeIfAged(long now, long maxAgeNanos, int minReadings,
                LongToDoubleFunction meanRunningUntil) {
            return null;
        }

        @Override
        public void retire() {
        }

        @Override
        public boolean isRetired() {
            return false;
        }

        @Override
        public long lastReadingNanos() {
            return 0;
        }

        @Override
        public long totalReadings() {
            return 0;
        }

        @Override
        public int openReadings() {
            return 0;
        }
    };

    boolean recordUnlessRetired(ReadingType type, int value, int failureFloor, long now);

    BlockReadings closeIfAged(long now, long maxAgeNanos, int minReadings, LongToDoubleFunction meanRunningUntil);

    void retire();

    boolean isRetired();

    long lastReadingNanos();

    long totalReadings();

    int openReadings();
}
