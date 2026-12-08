package com.palmyralabs.taskmesh.spi.pressure;

public interface PressureDetector {

    PressureDetector NONE = readings -> null;

    PressureBlock detect(BlockReadings readings);
}
