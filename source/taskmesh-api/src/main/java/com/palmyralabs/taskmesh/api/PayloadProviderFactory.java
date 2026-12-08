package com.palmyralabs.taskmesh.api;

public interface PayloadProviderFactory {

    PayloadProvider getProvider(String taskType);
}
