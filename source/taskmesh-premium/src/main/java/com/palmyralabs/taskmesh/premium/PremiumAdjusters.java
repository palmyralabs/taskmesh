package com.palmyralabs.taskmesh.premium;

import com.palmyralabs.taskmesh.standard.CurvedPressureAdjuster;

public final class PremiumAdjusters {

    private PremiumAdjusters() {
    }

    public static CurvedPressureAdjuster reflex() {
        return CurvedPressureAdjuster.everyBlockAboveD();
    }

    public static CurvedPressureAdjuster sentinel() {
        return CurvedPressureAdjuster.confirmedAboveD();
    }
}
