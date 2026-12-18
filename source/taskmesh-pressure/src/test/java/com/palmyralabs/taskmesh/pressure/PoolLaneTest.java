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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.pressure.basic.StepperAdjuster;
import com.palmyralabs.taskmesh.spi.max.pressure.PressureSnapshot;

class PoolLaneTest {

    private final AtomicInteger pool = new AtomicInteger(8);
    private final AtomicInteger active = new AtomicInteger(8);
    private final PoolLane lane = new PoolLane(16);

    PoolLaneTest() {
        lane.bindPool(pool::get, active::get, pool::set);
    }

    @Test
    void aStepResizesThePool() {
        lane.stepAllotment("any", 3);
        assertEquals(11, pool.get());
        lane.stepAllotment("other", -4);
        assertEquals(7, pool.get());
    }

    @Test
    void thePoolStaysBetweenOneAndTheMost() {
        lane.stepAllotment("any", 40);
        assertEquals(16, pool.get());
        lane.stepAllotment("any", -40);
        assertEquals(1, pool.get());
    }

    @Test
    void saturatedWhenEveryWorkerIsBusy() {
        assertTrue(lane.saturated("any"));
        active.set(5);
        assertFalse(lane.saturated("any"));
    }

    @Test
    void everyPartitionSharesOneCell() {
        assertEquals(PoolLane.POOL_KEY, lane.cellKey("905"));
        assertEquals(PoolLane.POOL_KEY, lane.cellKey("906"));
        assertEquals(ChannelSettings.Scope.PARTITION, lane.scopeOf(ChannelSettings.Scope.NODE));
    }

    @Test
    void theEngineCutsThePoolWhenLatencyIsAboveD() {
        long second = TimeUnit.SECONDS.toNanos(1);
        long[] now = { 1_000 * second };
        PressureEngine engine = PressureEngine.builder().channels(ChannelSettings.defaults()).lane(lane).nodeId("n1")
                .readingTrackers(() -> new BoundedReadingTracker(ReadingHistorySettings.defaults()))
                .detectors(LatencyPressureDetector::new).adjusters(StepperAdjuster::new).build();
        engine.setClock(() -> now[0]);
        pool.set(16);
        active.set(16);
        for (int i = 0; i < 32; i++) {
            engine.record(null, 1, i % 2 == 0 ? "905" : "906", ReadingType.SUCCESS, 5_000);
            engine.record(null, 2, null, ReadingType.SUCCESS, 5_000);
        }
        now[0] += 5 * second;
        engine.tick(now[0]);
        assertTrue(pool.get() < 16, "pool cut from 16 to " + pool.get());
        assertEquals(1, engine.snapshot().stream().map(PressureSnapshot::partitionKey).distinct().count(),
                "both Divisions and the node channel read into one pool cell");
    }
}
