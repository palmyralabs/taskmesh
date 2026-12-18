package com.palmyralabs.taskmesh.spi.max.pressure;

public record PressureSnapshot(int channel, String partitionKey, String scope, String state, int bandLow, int bandHigh,
        double target, double newest, double failureShare, int newestErrors, long readings, long blocks,
        int openReadings, long lastReadingAgoMillis, int allotment, int active, double meanRunning, int pool,
        int lastStep, String lastReason, long lastStepAgoMillis, double lastShare, double tail, double p95,
        double rawMean, java.util.Map<String, Integer> steps, String usageMode, double usageScore, String usageMembers,
        double usageL0, String usageL0Source, int liveNodes) {
}
