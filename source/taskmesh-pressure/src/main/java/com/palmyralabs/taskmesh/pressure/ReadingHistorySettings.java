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

public record ReadingHistorySettings(int blockSeconds, int minReadingsPerBlock, int slowestReadingsKept, int blocksKept,
        int staleAfterSeconds) {

    public static final int DEFAULT_BLOCK_SECONDS = 5;
    public static final int DEFAULT_MIN_READINGS_PER_BLOCK = 8;
    public static final int DEFAULT_SLOWEST_READINGS_KEPT = 256;
    public static final int DEFAULT_BLOCKS_KEPT = 32;
    public static final int DEFAULT_STALE_AFTER_SECONDS = 180;

    public static ReadingHistorySettings defaults() {
        return new ReadingHistorySettings(DEFAULT_BLOCK_SECONDS, DEFAULT_MIN_READINGS_PER_BLOCK,
                DEFAULT_SLOWEST_READINGS_KEPT, DEFAULT_BLOCKS_KEPT, DEFAULT_STALE_AFTER_SECONDS);
    }

    long staleAfterNanos() {
        return TimeUnit.SECONDS.toNanos(staleAfterSeconds);
    }

    public ReadingHistorySettings withBlockSeconds(int seconds) {
        return new ReadingHistorySettings(seconds, minReadingsPerBlock, slowestReadingsKept, blocksKept,
                staleAfterSeconds);
    }

    public ReadingHistorySettings withSlowestReadingsKept(int kept) {
        return new ReadingHistorySettings(blockSeconds, minReadingsPerBlock, kept, blocksKept, staleAfterSeconds);
    }
}
