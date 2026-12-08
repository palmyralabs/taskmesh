package com.palmyralabs.taskmesh.api;

@FunctionalInterface
public interface PressureSink {

    PressureSink NONE = (task, channel, partitionKey, type, value) -> {
    };

    void record(TaskRef task, int channel, String partitionKey, ReadingType type, int value);

    default PressureController bind(TaskRef task, int channel, String partitionKey) {
        if (this == NONE) {
            return PressureController.NONE;
        }
        PressureSink sink = this;
        return new PressureController() {
            @Override
            public void feedback(int value) {
                sink.record(task, channel, partitionKey, ReadingType.SUCCESS, value);
            }

            @Override
            public void error(int value) {
                sink.record(task, channel, partitionKey, ReadingType.ERROR, value);
            }

            @Override
            public void failure(int value) {
                sink.record(task, channel, partitionKey, ReadingType.FAILURE, value);
            }
        };
    }
}
