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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;

class ReadingTrackerTest {

    private static final long S = 1_000_000_000L;
    private static final LatencyPressureDetector DETECTOR = new LatencyPressureDetector();

    private static PressureBlock close(BoundedReadingTracker tracker, long now) {
        return DETECTOR.detect(tracker.closeIfAged(now, 5 * S, 8));
    }

    @Test
    void theSlowestHeapGivesTheSameBodyTailAndP95AsSortingEveryReading() {
        Random rnd = new Random(42);
        for (int n : new int[] { 20, 100, 256, 625, 2000, 5120 }) {
            BoundedReadingTracker tracker = new BoundedReadingTracker(256, 32);
            int[] all = new int[n];
            long sum = 0;
            for (int i = 0; i < n; i++) {
                all[i] = 100 + rnd.nextInt(400) + (rnd.nextInt(50) == 0 ? rnd.nextInt(3000) : 0);
                sum += all[i];
                tracker.record(ReadingType.SUCCESS, all[i], 0, i);
            }
            PressureBlock block = close(tracker, 5 * S);
            Arrays.sort(all);
            int drop = Math.max(1, n / 100);
            long dropped = 0;
            for (int i = n - drop; i < n; i++) {
                dropped += all[i];
            }
            assertEquals((double) (sum - dropped) / (n - drop), block.body(), 1e-9, "body at " + n);
            assertEquals(all[n - drop], block.tail(), 1e-9, "tail at " + n);
            assertEquals(all[(int) Math.floor(0.95 * (n - 1))], block.p95(), 1e-9, "p95 at " + n);
            assertEquals(n, block.readings());
        }
    }

    @Test
    void readingsPerSecondCountFromTheFirstReadingThenFromTheLastClose() {
        BoundedReadingTracker tracker = new BoundedReadingTracker(256, 32);
        for (int i = 0; i < 100; i++) {
            tracker.record(ReadingType.SUCCESS, 300, 0, 1 * S);
        }
        assertEquals(20, tracker.closeIfAged(6 * S, 5 * S, 8).readingsPerSecond(), 1e-9, "100 over 1 s to 6 s");
        for (int i = 0; i < 150; i++) {
            tracker.record(ReadingType.SUCCESS, 300, 0, 7 * S);
        }
        assertEquals(25, tracker.closeIfAged(12 * S, 5 * S, 8).readingsPerSecond(), 1e-9, "150 over 6 s to 12 s");
    }

    @Test
    void aBlockClosesOnlyByTimeWithEnoughReadings() {
        BoundedReadingTracker tracker = new BoundedReadingTracker(256, 32);
        for (int i = 0; i < 1000; i++) {
            tracker.record(ReadingType.SUCCESS, 300, 0, 0);
        }
        assertNull(tracker.closeIfAged(4 * S, 5 * S, 8), "not yet 5 s");
        assertEquals(1000, tracker.closeIfAged(5 * S, 5 * S, 8).readings());
        for (int i = 0; i < 7; i++) {
            tracker.record(ReadingType.SUCCESS, 300, 0, 6 * S);
        }
        assertNull(tracker.closeIfAged(20 * S, 5 * S, 8), "fewer than 8 readings: waits");
    }

    @Test
    void blockNumbersRunOneToThirtyTwoAndWrap() {
        BoundedReadingTracker tracker = new BoundedReadingTracker(256, 32);
        long now = 0;
        for (int expected = 1; expected <= 33; expected++) {
            for (int i = 0; i < 8; i++) {
                tracker.record(ReadingType.SUCCESS, 300, 0, now);
            }
            now += 5 * S;
            assertEquals(expected > 32 ? expected - 32 : expected, tracker.closeIfAged(now, 5 * S, 8).number());
        }
    }

    @Test
    void aClosedBlockStartsTheNextOneEmpty() {
        BoundedReadingTracker tracker = new BoundedReadingTracker(256, 32);
        for (int i = 0; i < 40; i++) {
            tracker.record(ReadingType.FAILURE, 100, 2000, 0);
        }
        PressureBlock failing = close(tracker, 5 * S);
        assertEquals(40, failing.failures());
        for (int i = 0; i < 40; i++) {
            tracker.record(ReadingType.SUCCESS, 300, 2000, 6 * S);
        }
        PressureBlock next = close(tracker, 11 * S);
        assertEquals(0, next.failures(), "nothing carried over from the failing block");
        assertEquals(300, next.body(), 1e-9);
        assertEquals(300, next.tail(), 1e-9);
    }
}
