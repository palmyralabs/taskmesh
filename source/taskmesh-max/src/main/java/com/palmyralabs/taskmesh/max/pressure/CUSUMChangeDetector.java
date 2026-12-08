package com.palmyralabs.taskmesh.max.pressure;

final class CUSUMChangeDetector extends AbstractChangeDetector {

    CUSUMChangeDetector(LoadShareScore share) {
        super(share);
    }

    @Override
    double step(double statistic, double llr) {
        return Math.max(0, statistic + llr);
    }

    @Override
    double threshold(double a) {
        return Math.log(a);
    }
}
