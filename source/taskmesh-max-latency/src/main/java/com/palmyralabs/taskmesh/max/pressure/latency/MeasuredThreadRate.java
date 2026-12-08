package com.palmyralabs.taskmesh.max.pressure.latency;

final class MeasuredThreadRate implements ThreadRate {

    static final int RATE_WINDOW_BLOCKS = 24;
    static final int RATE_FEWEST_BLOCKS = 6;

    @Override
    public double threadsFor(ModelReading reading, double docsPerSecond) {
        double measured = reading.history().docsPerRunningThread(RATE_WINDOW_BLOCKS, reading.holdLow(),
                reading.holdHigh(), RATE_FEWEST_BLOCKS);
        double perThread = measured > 0 ? measured
                : FormulaThreadRate.SOURCE_SHARE_OF_THREAD_TIME * 1000 / reading.target();
        return docsPerSecond / perThread;
    }
}
