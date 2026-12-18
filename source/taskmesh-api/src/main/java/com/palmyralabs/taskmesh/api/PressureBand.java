/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

public record PressureBand(int low, int high, double l0) {

    public PressureBand {
        if (low <= 0 || high <= low) {
            throw new IllegalArgumentException("a pressure band needs 0 < low < high, got " + low + "-" + high);
        }
        if (!(l0 > 0) || Double.isInfinite(l0)) {
            l0 = 0;
        }
    }

    public PressureBand(int low, int high) {
        this(low, high, 0);
    }

    public double midpoint() {
        return (low + high) / 2.0;
    }

    public static PressureBand parse(String text) {
        String[] parts = text.trim().split("\s*-\s*");
        if (parts.length != 2) {
            throw new IllegalArgumentException("a pressure band is written low-high, e.g. 250-450, not '" + text + "'");
        }
        return new PressureBand(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
    }

    @Override
    public String toString() {
        return low + "-" + high;
    }
}
