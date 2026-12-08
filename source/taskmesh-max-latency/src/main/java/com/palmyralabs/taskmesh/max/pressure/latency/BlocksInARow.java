package com.palmyralabs.taskmesh.max.pressure.latency;

final class BlocksInARow {

    private final int needed;
    private int count;

    BlocksInARow(int needed) {
        this.needed = needed;
    }

    void count(boolean matched) {
        count = matched ? count + 1 : 0;
    }

    boolean reached() {
        return count >= needed;
    }

    void reset() {
        count = 0;
    }
}
