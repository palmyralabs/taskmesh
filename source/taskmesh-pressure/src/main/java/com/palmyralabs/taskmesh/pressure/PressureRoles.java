/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.List;
import java.util.function.Supplier;

import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

record PressureRoles(Supplier<? extends ReadingTracker> readingTrackers, Supplier<? extends PressureDetector> detectors,
        Supplier<? extends UsageModeDetector> usageModes, Supplier<? extends PressureAdjuster> adjusters) {

    record Chosen(String role, Object implementation, boolean noOp) {

        String describe() {
            return role + " " + (noOp ? "NONE (no-op)" : implementation.getClass().getName());
        }
    }

    ReadingTracker readingTracker() {
        return orNone(readingTrackers.get(), ReadingTracker.NONE);
    }

    PressureDetector detector() {
        return orNone(detectors.get(), PressureDetector.NONE);
    }

    UsageModeDetector usageMode() {
        return orNone(usageModes.get(), UsageModeDetector.NONE);
    }

    PressureAdjuster adjuster() {
        return orNone(adjusters.get(), PressureAdjuster.NONE);
    }

    List<Chosen> chosen() {
        ReadingTracker tracker = readingTracker();
        PressureDetector detector = detector();
        UsageModeDetector usage = usageMode();
        PressureAdjuster adjuster = adjuster();
        return List.of(new Chosen("reading-tracker", tracker, tracker == ReadingTracker.NONE),
                new Chosen("detector", detector, detector == PressureDetector.NONE),
                new Chosen("usage-mode", usage, usage == UsageModeDetector.NONE),
                new Chosen("adjuster", adjuster, adjuster == PressureAdjuster.NONE));
    }

    private static <T> T orNone(T value, T none) {
        return value == null ? none : value;
    }
}
