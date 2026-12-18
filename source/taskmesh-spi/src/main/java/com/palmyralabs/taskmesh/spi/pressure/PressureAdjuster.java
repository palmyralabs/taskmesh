/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.spi.pressure;

import com.palmyralabs.taskmesh.api.PressureBand;

public interface PressureAdjuster {

    PressureAdjuster NONE = new PressureAdjuster() {

        @Override
        public int step(PressureView view, int current) {
            return 0;
        }

        @Override
        public double target(PressureBand band, UsageModeDetector.Mode mode) {
            return band.midpoint();
        }
    };

    int step(PressureView view, int current);

    double target(PressureBand band, UsageModeDetector.Mode mode);

    default String rule() {
        return null;
    }

    default double lastShare() {
        return 0;
    }

    default void refused() {
    }
}
