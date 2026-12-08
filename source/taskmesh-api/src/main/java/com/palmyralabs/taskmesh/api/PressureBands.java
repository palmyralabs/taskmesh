package com.palmyralabs.taskmesh.api;

@FunctionalInterface
public interface PressureBands {

    PressureBands NONE = (channel, partitionKey) -> null;

    PressureBand band(int channel, String partitionKey);
}
