/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

import java.util.List;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.standard.Curve;

public final class LoadShareScore {

    public enum Source {
        CALIBRATED, CALIBRATED_SHARED, OBSERVED, NONE
    }

    static final int OBSERVED_BLOCKS = 6;

    private double l0Observed;
    private double l0 = Double.NaN;
    private Source source = Source.NONE;

    static final Curve LAT = new Curve("sqrt", 0, 1);

    public void update(List<UsageModeDetector.Block> recent, PressureBand band, int liveNodes, boolean keepObservedL0) {
        double calibrated = band.l0();
        if (liveNodes > 1) {
            l0 = calibrated > 0 ? calibrated / liveNodes : Double.NaN;
            source = calibrated > 0 ? Source.CALIBRATED_SHARED : Source.NONE;
            return;
        }
        if (calibrated > 0) {
            l0 = calibrated;
            source = Source.CALIBRATED;
            return;
        }
        if (!keepObservedL0) {
            observe(recent, band);
        }
        l0 = l0Observed > 0 ? l0Observed : Double.NaN;
        source = l0Observed > 0 ? Source.OBSERVED : Source.NONE;
    }

    private void observe(List<UsageModeDetector.Block> recent, PressureBand band) {
        if (recent.size() < OBSERVED_BLOCKS) {
            return;
        }
        double t = band.midpoint();
        double sustained = Double.POSITIVE_INFINITY;
        for (UsageModeDetector.Block b : recent.subList(recent.size() - OBSERVED_BLOCKS, recent.size())) {
            if (!(b.body() <= t) || !(b.docsPerSecond() > 0) || Double.isInfinite(b.docsPerSecond())) {
                return;
            }
            sustained = Math.min(sustained, b.docsPerSecond());
        }
        if (sustained > l0Observed) {
            l0Observed = sustained;
        }
    }

    public double l0() {
        return l0;
    }

    public Source source() {
        return source;
    }

    public double observed() {
        return l0Observed;
    }

    public double of(double body, double docsPerSecond, PressureBand band) {
        double t = band.midpoint();
        if (!(l0 > 0) || Double.isNaN(body) || Double.isNaN(docsPerSecond) || t <= band.low()) {
            return Double.NaN;
        }
        double x = Math.max(0, (body - band.low()) / (t - band.low()));
        return LAT.extended(x) - docsPerSecond / l0;
    }
}
