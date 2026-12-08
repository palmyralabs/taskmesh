package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.Classification;
import com.palmyralabs.taskmesh.api.FailureClassifier;
import com.palmyralabs.taskmesh.exception.NonRetryableException;

public class DefaultFailureClassifier implements FailureClassifier {

    @Override
    public Classification classify(Throwable failure) {
        if (failure instanceof NonRetryableException nre) {
            return new Classification(false, nre.reasonCode());
        }
        return new Classification(true, failure.getClass().getSimpleName());
    }
}
