package com.palmyralabs.taskmesh.api;

public interface TaskProcessor {

    String taskType();

    void process(TaskContext ctx) throws Exception;

    default void onStart(TaskContext ctx) {
    }

    default void onTerminal(TerminalContext ctx) {
    }
}
