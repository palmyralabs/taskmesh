package com.palmyralabs.taskmesh.standard;

interface GrowthPolicy {

    void noteWhereLatencyIs(ModelReading reading);

    double lastShare();

    Step decide(ModelReading reading, TailGuard tail);
}
