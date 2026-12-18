/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

import java.util.function.DoubleUnaryOperator;

public record Curve(String base, double from, double to) {

    DoubleUnaryOperator baseFunction() {
        return switch (base) {
        case "sin" -> Math::sin;
        case "log" -> Math::log;
        case "sqrt" -> Math::sqrt;
        case "tan" -> Math::tan;
        default -> throw new IllegalArgumentException("unknown curve base '" + base + "'");
        };
    }

    public DoubleUnaryOperator normalised() {
        DoubleUnaryOperator function = baseFunction();
        double atFrom = function.applyAsDouble(from);
        double atTo = function.applyAsDouble(to);
        return u -> (function.applyAsDouble(from + (to - from) * Math.min(1, Math.max(0, u))) - atFrom)
                / (atTo - atFrom);
    }

    public DoubleUnaryOperator mirrored() {
        DoubleUnaryOperator rising = normalised();
        return u -> 1 - rising.applyAsDouble(1 - Math.min(1, Math.max(0, u)));
    }

    public double extended(double u) {
        DoubleUnaryOperator function = baseFunction();
        double atFrom = function.applyAsDouble(from);
        return (function.applyAsDouble(from + (to - from) * u) - atFrom) / (function.applyAsDouble(to) - atFrom);
    }

    @Override
    public String toString() {
        return base + ":" + from + ":" + to;
    }
}
