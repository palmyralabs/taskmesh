package com.palmyralabs.taskmesh.max.pressure.latency;

final class FormulaThreadRate implements ThreadRate {

    static final double SOURCE_SHARE_OF_THREAD_TIME = 0.93;

    @Override
    public double threadsFor(ModelReading reading, double docsPerSecond) {
        return docsPerSecond * reading.target() / 1000 / SOURCE_SHARE_OF_THREAD_TIME;
    }
}
