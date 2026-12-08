package com.palmyralabs.taskmesh.api;

public interface HistoryWriter {

    void record(HistoryEvent event);
}
