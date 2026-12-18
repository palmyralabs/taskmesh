/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

public interface CountListener {

    CountListener NONE = new CountListener() {

        @Override
        public void onChanged(int count) {
        }

        @Override
        public void onChanged(int count, long nanos) {
        }
    };

    void onChanged(int count);

    void onChanged(int count, long nanos);
}
