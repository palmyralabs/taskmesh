/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public final class PoolLane implements SteeredLane {

    public static final String POOL_KEY = "pool";

    private final int maxPool;
    private volatile IntSupplier poolSize = () -> 0;
    private volatile IntSupplier activeWorkers = () -> 0;
    private volatile IntConsumer resizePool = size -> {
    };

    public PoolLane(int maxPool) {
        this.maxPool = Math.max(1, maxPool);
    }

    public void bindPool(IntSupplier poolSize, IntSupplier activeWorkers, IntConsumer resizePool) {
        this.poolSize = poolSize;
        this.activeWorkers = activeWorkers;
        this.resizePool = resizePool;
    }

    @Override
    public int allotment(String partitionKey) {
        return currentPool();
    }

    @Override
    public int active(String partitionKey) {
        return activeTotal();
    }

    @Override
    public int activeTotal() {
        return activeWorkers.getAsInt();
    }

    @Override
    public int currentPool() {
        return poolSize.getAsInt();
    }

    @Override
    public int maxPool() {
        return maxPool;
    }

    @Override
    public int minAllotment() {
        return 1;
    }

    @Override
    public void stepAllotment(String partitionKey, int step) {
        int next = Math.max(1, Math.min(maxPool, currentPool() + step));
        resizePool.accept(next);
    }

    @Override
    public void setCeiling(int ceiling) {
    }

    @Override
    public boolean saturated(String partitionKey) {
        return activeTotal() >= currentPool();
    }

    @Override
    public void cycle() {
    }

    @Override
    public ChannelSettings.Scope scopeOf(ChannelSettings.Scope declared) {
        return ChannelSettings.Scope.PARTITION;
    }

    @Override
    public String cellKey(String partitionKey) {
        return POOL_KEY;
    }
}
