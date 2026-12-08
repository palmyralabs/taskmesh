package com.palmyralabs.taskmesh.max.pressure;

record BlockSummary(long closedAtNanos, int number, int readings, double body, double averageOfAll, double tail,
        double p95, int failures, int errors, double meanRunning, double readingsPerSecond) {

    double failureShare() {
        return readings == 0 ? 0 : (double) failures / readings;
    }
}
