/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class SimpleCountTrackerTest {

    private static final long S = TimeUnit.SECONDS.toNanos(1);
    private static final long MS = TimeUnit.MILLISECONDS.toNanos(1);

    private long now;
    private final SimpleCountTracker tracker = new SimpleCountTracker(() -> now);

    @Test
    void theMeanWeighsEachCountByHowLongItRan() {
        tracker.onChanged(29, 0);
        tracker.onChanged(21, 1200 * MS);
        tracker.onChanged(12, 3700 * MS);
        assertEquals((29 * 1.2 + 21 * 2.5 + 12 * 1.3) / 5, tracker.rollUp(5 * S), 1e-9);
    }

    @Test
    void aCountThatDoesNotChangeIsItsOwnMean() {
        tracker.onChanged(10, 0);
        assertEquals(10, tracker.rollUp(5 * S), 1e-9);
        assertEquals(10, tracker.rollUp(10 * S), 1e-9, "the next block starts where the last one closed");
    }

    @Test
    void eachRollUpCoversOnlyTheTimeSinceTheLastOne() {
        tracker.onChanged(20, 0);
        tracker.rollUp(5 * S);
        tracker.onChanged(10, 7 * S);
        assertEquals((20 * 2 + 10 * 3) / 5.0, tracker.rollUp(10 * S), 1e-9);
    }

    @Test
    void nothingCountedYetIsUnknown() {
        assertTrue(Double.isNaN(tracker.rollUp(5 * S)));
    }

    @Test
    void theOneArgumentChangeUsesTheClock() {
        now = 0;
        tracker.onChanged(4);
        now = 2 * S;
        tracker.onChanged(8);
        now = 4 * S;
        assertEquals(6, tracker.rollUp(now), 1e-9);
    }

    @Test
    void anEarlierTimestampCountsNoTime() {
        tracker.onChanged(10, 2 * S);
        tracker.onChanged(30, 1 * S);
        tracker.onChanged(10, 2 * S);
        assertEquals(10, tracker.rollUp(4 * S), 1e-9);
    }

    @Test
    void aNegativeCountIsZero() {
        tracker.onChanged(-3, 0);
        assertEquals(0, tracker.rollUp(5 * S), 1e-9);
    }
}
