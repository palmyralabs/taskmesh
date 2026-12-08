package com.palmyralabs.taskmesh.api;

public interface TaskContext extends TaskInfo {

    void checkpoint();

    boolean isOwnershipValid();

    boolean isPauseRequested();

    boolean isShutdownRequested();

    ProgressReporter progress();

    ErrorLogger errorLogger();

    default PressureController pressure(int channel) {
        return PressureController.NONE;
    }

    default PressureController pressure(int channel, String partitionKey) {
        return PressureController.NONE;
    }
}
