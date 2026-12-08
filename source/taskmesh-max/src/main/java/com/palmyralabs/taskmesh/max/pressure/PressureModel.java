package com.palmyralabs.taskmesh.max.pressure;

public interface PressureModel {

    int step(String key, PressureView view, int current);

    double target(com.palmyralabs.taskmesh.api.PressureBand band);

    default double target(com.palmyralabs.taskmesh.api.PressureBand band, UsageModeDetector.Mode mode) {
        return target(band);
    }

    default double lastShare(String key) {
        return 0;
    }

    default String rule(String key) {
        return null;
    }

    default void refused(String key) {
    }

    default void forget(String key) {
    }
}
