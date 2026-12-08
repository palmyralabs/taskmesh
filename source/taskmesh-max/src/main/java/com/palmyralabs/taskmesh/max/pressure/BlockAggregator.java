package com.palmyralabs.taskmesh.max.pressure;

import com.palmyralabs.taskmesh.api.ReadingType;

final class BlockAggregator {

    static final int MIN_READINGS_TO_TRIM_SLOWEST = 20;

    private final int slowestReadingsKept;
    private Totals totals;

    private static final class Totals {
        long startedAtNanos;
        int readings;
        int timedReadings;
        long latencySum;
        int failures;
        int errors;
        final SlowestReadings slowest;

        Totals(int slowestReadingsKept) {
            this.slowest = new SlowestReadings(slowestReadingsKept);
        }
    }

    private record Trimmed(double body, double tail, double p95) {
    }

    BlockAggregator(int slowestReadingsKept) {
        this.slowestReadingsKept = Math.max(1, slowestReadingsKept);
        this.totals = new Totals(this.slowestReadingsKept);
    }

    void record(ReadingType type, int value, int failureFloor, long now) {
        int latency = Math.max(0, value);
        if (type == ReadingType.FAILURE) {
            latency = Math.max(latency, failureFloor);
            totals.failures++;
        } else {
            if (type == ReadingType.ERROR) {
                totals.errors++;
            }
            totals.timedReadings++;
            totals.slowest.add(latency);
        }
        if (totals.readings == 0) {
            totals.startedAtNanos = now;
        }
        totals.readings++;
        totals.latencySum += latency;
    }

    int readings() {
        return totals.readings;
    }

    long startedAtNanos() {
        return totals.startedAtNanos;
    }

    BlockSummary close(long now, int number, double meanRunning, long countedFromNanos) {
        Totals closing = totals;
        Trimmed trimmed = trimSlowestReadings(closing);
        startNextBlock();
        double seconds = (now - countedFromNanos) / 1e9;
        return new BlockSummary(now, number, closing.readings, trimmed.body(),
                (double) closing.latencySum / closing.readings, trimmed.tail(), trimmed.p95(), closing.failures,
                closing.errors, meanRunning, seconds > 0 ? closing.readings / seconds : Double.NaN);
    }

    private void startNextBlock() {
        totals = new Totals(slowestReadingsKept);
    }

    private static Trimmed trimSlowestReadings(Totals totals) {
        int drop = totals.readings >= MIN_READINGS_TO_TRIM_SLOWEST
                ? Math.min(totals.timedReadings, Math.max(1, totals.readings / 100))
                : 0;
        double average = (double) totals.latencySum / totals.readings;
        if (drop == 0) {
            return new Trimmed(average, Double.NaN, Double.NaN);
        }
        int[] slowestSorted = totals.slowest.sorted();
        int aboveP95 = totals.timedReadings - 1 - (int) Math.floor(0.95 * (totals.timedReadings - 1));
        double p95 = aboveP95 < slowestSorted.length ? slowestSorted[slowestSorted.length - 1 - aboveP95]
                : slowestSorted[0];
        drop = Math.min(drop, slowestSorted.length);
        long dropped = 0;
        for (int i = slowestSorted.length - drop; i < slowestSorted.length; i++) {
            dropped += slowestSorted[i];
        }
        double body = (double) (totals.latencySum - dropped) / (totals.readings - drop);
        return new Trimmed(body, slowestSorted[slowestSorted.length - drop], p95);
    }
}
