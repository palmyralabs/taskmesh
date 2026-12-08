package com.palmyralabs.taskmesh.spi.pressure;

import java.util.Arrays;

public record BlockReadings(long closedAtNanos, int number, int readings, int timedReadings, long latencySum,
        int failures, int errors, int[] slowestSorted, double meanRunning, double readingsPerSecond) {

    public BlockReadings {
        slowestSorted = slowestSorted == null ? new int[0] : Arrays.copyOf(slowestSorted, slowestSorted.length);
    }

    @Override
    public int[] slowestSorted() {
        return Arrays.copyOf(slowestSorted, slowestSorted.length);
    }

    public double averageOfAll() {
        return readings == 0 ? Double.NaN : (double) latencySum / readings;
    }
}
