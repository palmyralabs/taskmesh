package com.palmyralabs.taskmesh.max.pressure.latency;

final class SRChangeDetector extends AbstractChangeDetector {

    SRChangeDetector(LoadShareScore share) {
        super(share);
    }

    @Override
    double step(double statistic, double llr) {
        return (1 + statistic) * Math.exp(Math.min(50, llr));
    }

    @Override
    double threshold(double a) {
        return a;
    }
}
