/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public abstract class TypedPayloadProvider<T> implements PayloadProvider {

    protected abstract T loadTyped(TaskRef taskRef) throws Exception;

    @Override
    public final Object load(TaskRef taskRef) throws Exception {
        return loadTyped(taskRef);
    }
}
