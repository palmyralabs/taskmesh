package com.palmyralabs.taskmesh.spi.pressure;

public record PressureBlock(long closedAtNanos, int number, int readings, double body, double averageOfAll, double tail,
        double p95, int failures, int errors, double meanRunning, double readingsPerSecond) {

    public double failureShare() {
        return readings == 0 ? 0 : (double) failures / readings;
    }
}
