package com.palmyralabs.taskmesh.spi.max.lane;

public record PartitionSnapshot(String partitionKey, int allotment, int active, int queued, long taken,
        boolean saturated, boolean live) {
}
