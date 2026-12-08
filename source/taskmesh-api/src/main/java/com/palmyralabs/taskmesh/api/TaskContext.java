package com.palmyralabs.taskmesh.api;

public interface TaskContext extends TaskInfo {

    void checkpoint();

    boolean isOwnershipValid();

    boolean isPauseRequested();

    boolean isShutdownRequested();

    ProgressReporter progress();

    ErrorLogger errorLogger();

    default Pressure pressure(int channel) {
        return Pressure.NONE;
    }

    default Pressure pressure(int channel, String partitionKey) {
        return Pressure.NONE;
    }
}
