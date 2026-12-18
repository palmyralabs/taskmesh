/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import java.util.ArrayDeque;
import java.util.Deque;

final class OverclockThroughput {

    static final int BLOCKS_PER_MINUTE = 12;
    static final double LATEST_MINUTE_WEIGHT = 0.6;
    static final double MINUTE_BEFORE_WEIGHT = 0.4;

    private final Deque<Double> docsPerSecond = new ArrayDeque<>();

    void add(double rate) {
        if (Double.isNaN(rate) || Double.isInfinite(rate)) {
            return;
        }
        docsPerSecond.addLast(rate);
        if (docsPerSecond.size() > 2 * BLOCKS_PER_MINUTE) {
            docsPerSecond.removeFirst();
        }
    }

    boolean hasTwoMinutes() {
        return docsPerSecond.size() == 2 * BLOCKS_PER_MINUTE;
    }

    double weighted() {
        double minuteBefore = 0;
        double latestMinute = 0;
        int position = 0;
        for (double rate : docsPerSecond) {
            if (position++ < BLOCKS_PER_MINUTE) {
                minuteBefore += rate;
            } else {
                latestMinute += rate;
            }
        }
        return (LATEST_MINUTE_WEIGHT * latestMinute + MINUTE_BEFORE_WEIGHT * minuteBefore) / BLOCKS_PER_MINUTE;
    }

    boolean paysNoMoreThan(double l0) {
        return hasTwoMinutes() && weighted() <= l0;
    }

    void reset() {
        docsPerSecond.clear();
    }
}
