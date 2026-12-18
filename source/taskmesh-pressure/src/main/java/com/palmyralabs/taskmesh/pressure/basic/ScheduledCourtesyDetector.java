package com.palmyralabs.taskmesh.pressure.basic;

import java.time.Clock;
import java.time.ZonedDateTime;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

public final class ScheduledCourtesyDetector implements UsageModeDetector {

    private final CourtesySchedule schedule;
    private final Clock clock;
    private Mode mode = Mode.NORMAL;

    public ScheduledCourtesyDetector(CourtesySchedule schedule, Clock clock) {
        this.schedule = schedule;
        this.clock = clock;
    }

    @Override
    public Mode add(Block block, PressureBand band) {
        return mode();
    }

    @Override
    public Mode mode() {
        mode = schedule.covers(ZonedDateTime.now(clock)) ? Mode.COURTESY : Mode.NORMAL;
        return mode;
    }

    @Override
    public void reset() {
        mode = Mode.NORMAL;
    }

    @Override
    public double score() {
        return Double.NaN;
    }
}
