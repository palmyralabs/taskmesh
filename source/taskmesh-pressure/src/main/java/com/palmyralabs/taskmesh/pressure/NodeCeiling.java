/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

final class NodeCeiling {

    static final int NONE = Integer.MAX_VALUE;

    private final SteeredLane lane;
    private volatile int ceiling = NONE;

    NodeCeiling(SteeredLane lane) {
        this.lane = lane;
    }

    int value() {
        return ceiling;
    }

    int threads() {
        int pool = lane.currentPool();
        return ceiling == NONE ? pool : Math.min(ceiling, Math.max(pool, 1));
    }

    boolean step(int from, int step) {
        if (step > 0 && ceiling == NONE) {
            return false;
        }
        int next = Math.max(Math.max(1, lane.minAllotment()), from + step);
        ceiling = next >= lane.maxPool() ? NONE : next;
        lane.setCeiling(ceiling);
        return true;
    }

    String describe() {
        return ceiling == NONE ? "none" : String.valueOf(ceiling);
    }
}
