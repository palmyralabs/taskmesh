package com.palmyralabs.taskmesh.max.pressure;

import java.util.function.LongSupplier;

final class SimpleCountTracker implements CountListener {

    private final LongSupplier clock;
    private boolean started;
    private int count;
    private long countedUntilNanos;
    private long blockStartNanos;
    private double countNanos;

    SimpleCountTracker(LongSupplier clock) {
        this.clock = clock;
    }

    @Override
    public synchronized void onChanged(int count) {
        onChanged(count, clock.getAsLong());
    }

    @Override
    public synchronized void onChanged(int count, long nanos) {
        if (!started) {
            started = true;
            countedUntilNanos = nanos;
            blockStartNanos = nanos;
        }
        countUntil(nanos);
        this.count = Math.max(0, count);
    }

    synchronized double rollUp(long nanos) {
        if (!started) {
            return Double.NaN;
        }
        countUntil(nanos);
        long span = countedUntilNanos - blockStartNanos;
        double mean = span > 0 ? countNanos / span : count;
        countNanos = 0;
        blockStartNanos = countedUntilNanos;
        return mean;
    }

    private void countUntil(long nanos) {
        if (nanos > countedUntilNanos) {
            countNanos += (double) count * (nanos - countedUntilNanos);
            countedUntilNanos = nanos;
        }
    }
}
