/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

record Step(boolean decided, int threads, String rule) {

    static final Step CARRY_ON = new Step(false, 0, null);
    static final Step HOLD = new Step(true, 0, null);

    static Step of(int threads, String rule) {
        return new Step(true, threads, rule);
    }
}
