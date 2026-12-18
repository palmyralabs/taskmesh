/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public interface PressureController {

    PressureController NONE = new PressureController() {
        @Override
        public void feedback(int value) {
        }

        @Override
        public void error(int value) {
        }

        @Override
        public void failure(int value) {
        }
    };

    void feedback(int value);

    void error(int value);

    void failure(int value);
}
