package com.palmyralabs.taskmesh.pressure.starter;

import org.springframework.beans.factory.ObjectProvider;

import com.palmyralabs.taskmesh.api.PressureBands;
import com.palmyralabs.taskmesh.pressure.PressureEngine;
import com.palmyralabs.taskmesh.pressure.SteeredLane;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;

public final class PressureEngines {

    private PressureEngines() {
    }

    public static PressureEngine of(TaskmeshProperties properties, SteeredLane lane, String nodeId,
            ObjectProvider<PressureBands> bands, ObjectProvider<ReadingTracker> readingTrackers,
            ObjectProvider<PressureDetector> detectors, ObjectProvider<UsageModeDetector> usageModes,
            ObjectProvider<PressureAdjuster> adjusters) {
        PressureEngine engine = PressureEngine.builder().readingHistory(PressureSettings.readingHistory(properties))
                .timerRules(PressureSettings.timerRules(properties)).channels(PressureSettings.channels(properties))
                .lane(lane).nodeId(nodeId).readingTrackers(readingTrackers::getObject).detectors(detectors::getObject)
                .usageModes(usageModes::getObject).adjusters(adjusters::getObject).build();
        engine.setBands(bands.getIfAvailable(() -> PressureBands.NONE));
        return engine;
    }
}
