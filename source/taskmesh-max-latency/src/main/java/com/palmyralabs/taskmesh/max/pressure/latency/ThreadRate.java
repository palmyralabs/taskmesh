package com.palmyralabs.taskmesh.max.pressure.latency;

interface ThreadRate {

    double threadsFor(ModelReading reading, double docsPerSecond);
}
