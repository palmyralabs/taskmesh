package com.palmyralabs.taskmesh.api;

@FunctionalInterface
public interface PayloadProvider {

    Object load(TaskRef taskRef) throws Exception;
}
