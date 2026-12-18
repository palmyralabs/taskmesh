/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InFlightWindowTest {

    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);
    private static final int INTERVAL = 5;
    private static final int QUEUE_CAPACITY = 20;

    private static InFlightWindow window() {
        return new InFlightWindow(INTERVAL, QUEUE_CAPACITY, "node-1");
    }

    private static void run(InFlightWindow window, int perCycle, int cycles, long startLevel, int refillEvery) {
        long level = startLevel;
        for (int cycle = 0; cycle <= cycles; cycle++) {
            window.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - perCycle);
            if (refillEvery > 0 && cycle % refillEvery == 0) {
                int refill = perCycle * refillEvery;
                window.promoted(refill);
                level += refill;
            }
        }
    }

    @Test
    void beforeTwoSamplesExistItUsesTheFloorAndItsBand() {
        InFlightWindow window = window();

        window.observe(5_000, 0);
        assertEquals(InFlightWindow.MIN_LOW_ROWS, window.low(), "no history yet — use the floor");
        assertEquals(4 * InFlightWindow.MIN_LOW_ROWS, window.high());

        window.observe(4_500, INTERVAL * SECOND);
        assertEquals(InFlightWindow.MIN_LOW_ROWS, window.low(), "one sample is still not two");
    }

    @Test
    void aSteadyDrainProducesAWindowOfAboutTenSecondsOfWork() {
        InFlightWindow window = window();
        run(window, 500, 8, 20_000, 1);

        assertTrue(window.low() >= 1_000 && window.low() <= 2_500,
                "100 rows/s for 10 s at a widening near 1.0-2.0, got " + window.low());
        double ratio = (double) window.high() / window.low();
        assertEquals(4.0, ratio, 0.01, "high = 4 x low: a 10-40 s window");
    }

    @Test
    void aRateSpikeAtMostDoublesTheWindowPerCycle() {
        InFlightWindow window = window();
        run(window, 50, 6, 2_000, 1);
        int before = window.high();
        window.observe(0, 7L * INTERVAL * SECOND);
        window.observe(0, 8L * INTERVAL * SECOND);
        assertTrue(window.high() <= 2 * before * 2, "two cycles, at most 4x: " + before + " -> " + window.high());
        assertTrue(window.low() <= window.high(), "low stays under high");
    }

    @Test
    void wideningStartsAtTheSpecifiedSeed() {
        assertEquals(1.6, InFlightWindow.INITIAL_WIDENING, 0.001);
    }

    @Test
    void theHysteresisBandSurvivesTheFloor() {
        InFlightWindow tight = window();
        run(tight, 10, 8, 3_000, 1);

        assertEquals(InFlightWindow.MIN_LOW_ROWS, tight.low(), "the floor holds");
        assertTrue(tight.high() > tight.low(),
                "and high must stay above it, not collapse onto it: " + tight.low() + ".." + tight.high());
    }

    @Test
    void aLargeQueueRaisesTheFloor() {
        InFlightWindow window = new InFlightWindow(INTERVAL, 2_500, "node-1");
        window.observe(0, 0);
        assertEquals(5_000, window.low(), "2 x 2500");
    }

    @Test
    void highIsCappedAtTheSafetyCeiling() {
        InFlightWindow capped = window();
        run(capped, 100_000, 8, 2_000_000, 1);

        assertTrue(capped.high() <= InFlightWindow.MAX_HIGH_ROWS, "capped, got " + capped.high());
    }

    @Test
    void rowsThePromoterAddedAreNotCountedAsConsumption() {
        InFlightWindow counted = window();
        InFlightWindow blind = window();
        for (int cycle = 0; cycle <= 4; cycle++) {
            counted.observe(1_000, (long) cycle * INTERVAL * SECOND);
            counted.promoted(500);
            blind.observe(1_000, (long) cycle * INTERVAL * SECOND);
        }

        assertTrue(counted.low() > blind.low(),
                "declaring the refill should raise measured consumption, " + blind.low() + " vs " + counted.low());
    }

    private static InFlightWindow alwaysHungry() {
        return new InFlightWindow(INTERVAL, 2_500, "node-1");
    }

    @Test
    void wideningConvergesOnTheObservedRefillGap() {
        InFlightWindow window = alwaysHungry();
        run(window, 200, 200, 2_000, 4);

        assertTrue(window.widening() > 2.0 && window.widening() < 6.0,
                "waiting 4 cycles per refill should pull X towards 4, got " + window.widening());
    }

    @Test
    void aNodeRefillingEveryCycleSettlesNearTheFloor() {
        InFlightWindow window = window();
        run(window, 200, 120, 40_000, 1);

        assertTrue(window.widening() < 2.0, "no contention means no widening needed, got " + window.widening());
    }

    @Test
    void cyclesWhereNoRefillWasNeededAreNotCountedAsContention() {
        InFlightWindow window = window();
        long level = 90_000;
        for (int cycle = 0; cycle <= 120; cycle++) {
            window.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - 10);
            if (cycle % 20 == 0) {
                window.promoted(200);
                level += 200;
            }
        }

        assertTrue(window.widening() < 2.5,
                "20 comfortable cycles between refills is not a 20-cycle contention gap, got " + window.widening());
    }

    @Test
    void wideningDoesNotOscillateUnderSteadyLoad() {
        InFlightWindow window = window();
        run(window, 200, 40, 40_000, 2);
        double settled = window.widening();

        double min = settled;
        double max = settled;
        for (int cycle = 41; cycle <= 140; cycle++) {
            window.observe(Math.max(0, 4_000 - (cycle % 2) * 200), (long) cycle * INTERVAL * SECOND);
            if (cycle % 2 == 0) {
                window.promoted(400);
            }
            min = Math.min(min, window.widening());
            max = Math.max(max, window.widening());
        }

        assertTrue(max / min < 1.5, "X should settle under steady load, not hunt: swung " + min + " .. " + max);
    }

    @Test
    void wideningMovesSmoothlyRatherThanInSteps() {
        InFlightWindow window = window();
        run(window, 200, 40, 40_000, 1);
        double before = window.widening();

        window.observe(0, 200L * INTERVAL * SECOND);

        double jump = window.widening() / before;
        assertTrue(jump < 1.2, "even an empty window must not jerk X, moved x" + jump);
        assertTrue(window.widening() > before, "but it should still move up");
    }

    @Test
    void anErraticRefillGapBuysMoreHeadroomThanASteadyOneWithTheSameMean() {
        InFlightWindow steady = alwaysHungry();
        long level = 2_000;
        for (int cycle = 0; cycle <= 200; cycle++) {
            steady.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - 200);
            if (cycle % 3 == 0) {
                steady.promoted(600);
                level += 600;
            }
        }

        InFlightWindow erratic = alwaysHungry();
        level = 2_000;
        boolean shortGap = true;
        int next = 0;
        for (int cycle = 0; cycle <= 200; cycle++) {
            erratic.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - 200);
            if (cycle >= next) {
                erratic.promoted(600);
                level += 600;
                next = cycle + (shortGap ? 1 : 5);
                shortGap = !shortGap;
            }
        }

        assertTrue(erratic.widening() > steady.widening(), "volatile refill timing should carry more margin: steady="
                + steady.widening() + " erratic=" + erratic.widening());
    }

    @Test
    void aPerfectlySteadyGapCarriesNoVolatilityMargin() {
        InFlightWindow window = window();
        run(window, 200, 120, 40_000, 2);

        assertTrue(window.widening() < 3.0,
                "a steady gap of 2 should not inflate X much beyond 2, got " + window.widening());
    }

    @Test
    void wideningIsHeldWithinItsHardBounds() {
        InFlightWindow window = window();
        for (int cycle = 0; cycle < 400; cycle++) {
            window.observe(0, (long) cycle * INTERVAL * SECOND);
        }
        assertTrue(window.widening() <= InFlightWindow.MAX_WIDENING + 0.001,
                "never above the ceiling, got " + window.widening());
        assertTrue(window.widening() >= InFlightWindow.MIN_WIDENING, "never below the floor, got " + window.widening());
    }

    @Test
    void d5DrainToTheFloorThenRampBack() {
        InFlightWindow w = window();
        long level = 2_000;
        int cycle = 0;
        for (; cycle < 30; cycle++) {
            w.observe(level, (long) cycle * INTERVAL * SECOND);
            level -= 100;
            w.promoted(100);
            level += 100;
        }
        int steadyLow = w.low();
        for (; cycle < 60; cycle++) {
            w.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - 100);
        }
        int drainedLow = w.low();
        int rampCycles = 0;
        for (; cycle < 120 && w.low() < steadyLow * 0.9; cycle++, rampCycles++) {
            w.observe(level, (long) cycle * INTERVAL * SECOND);
            level = Math.max(0, level - 100);
            w.promoted(100);
            level += 100;
        }
        System.out.println("[D5] steadyLow=" + steadyLow + " drainedLow=" + drainedLow + " rampCycles=" + rampCycles);
        assertTrue(drainedLow < steadyLow, "drained " + drainedLow + " < steady " + steadyLow);
        assertEquals(64, drainedLow, "an idle node falls to the floor");
        assertTrue(rampCycles <= 10, "back to 90% of the steady window in " + rampCycles + " cycles");
    }
}
