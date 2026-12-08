package com.palmyralabs.taskmesh.max.pressure.latency;

interface GrowthPolicy {

    void noteWhereLatencyIs(ModelReading reading);

    double lastShare();

    Step decide(ModelReading reading, TailGuard tail);
}
