/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.function.Function;

public interface SteeredLane {

    int allotment(String partitionKey);

    int active(String partitionKey);

    int activeTotal();

    int currentPool();

    int maxPool();

    int minAllotment();

    void stepAllotment(String partitionKey, int step);

    void setCeiling(int ceiling);

    default boolean saturated(String partitionKey) {
        return true;
    }

    void cycle();

    default boolean forget(String partitionKey) {
        return true;
    }

    default void countRunningWith(Function<String, CountListener> listeners) {
    }

    default ChannelSettings.Scope scopeOf(ChannelSettings.Scope declared) {
        return declared;
    }

    default String cellKey(String partitionKey) {
        return partitionKey;
    }
}
