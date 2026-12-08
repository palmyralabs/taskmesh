package com.palmyralabs.taskmesh.max.pressure.latency;

record Step(boolean decided, int threads, String rule) {

    static final Step CARRY_ON = new Step(false, 0, null);
    static final Step HOLD = new Step(true, 0, null);

    static Step of(int threads, String rule) {
        return new Step(true, threads, rule);
    }
}
