package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.PayloadProvider;
import com.palmyralabs.taskmesh.api.PayloadProviderFactory;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class SingleProviderPayloadProviderFactory implements PayloadProviderFactory {

    private final PayloadProvider provider;

    @Override
    public PayloadProvider getProvider(String taskType) {
        return provider;
    }
}
