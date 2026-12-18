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
