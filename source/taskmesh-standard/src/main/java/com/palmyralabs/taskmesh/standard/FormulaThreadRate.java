/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

final class FormulaThreadRate implements ThreadRate {

    static final double SOURCE_SHARE_OF_THREAD_TIME = 0.93;

    @Override
    public double threadsFor(ModelReading reading, double docsPerSecond) {
        return docsPerSecond * reading.target() / 1000 / SOURCE_SHARE_OF_THREAD_TIME;
    }
}
