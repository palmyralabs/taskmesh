/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.basic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector.Mode;

class ScheduledCourtesyDetectorTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final CourtesySchedule OFFICE = CourtesySchedule.parse("MON-FRI 09:30-18:00, SAT 09:30-13:00");

    private static ZonedDateTime at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, IST);
    }

    @Test
    void weekdayOfficeHoursAreCovered() {
        assertTrue(OFFICE.covers(at(9, 9, 30)), "Wednesday 09:30");
        assertTrue(OFFICE.covers(at(9, 17, 59)), "Wednesday 17:59");
        assertFalse(OFFICE.covers(at(9, 18, 0)), "Wednesday 18:00 ends the window");
        assertFalse(OFFICE.covers(at(9, 9, 29)), "Wednesday 09:29");
    }

    @Test
    void saturdayHasItsOwnWindowAndSundayNone() {
        assertTrue(OFFICE.covers(at(12, 12, 0)), "Saturday noon");
        assertFalse(OFFICE.covers(at(12, 14, 0)), "Saturday afternoon");
        assertFalse(OFFICE.covers(at(13, 12, 0)), "Sunday noon");
    }

    @Test
    void aRangeCanWrapThroughTheWeekend() {
        CourtesySchedule wrap = CourtesySchedule.parse("FRI-MON 10:00-11:00");
        assertTrue(wrap.covers(at(13, 10, 30)), "Sunday");
        assertTrue(wrap.covers(at(14, 10, 30)), "Monday");
        assertFalse(wrap.covers(at(15, 10, 30)), "Tuesday");
    }

    @Test
    void anEmptyScheduleIsAlwaysNormal() {
        assertTrue(CourtesySchedule.parse("").isEmpty());
        assertTrue(CourtesySchedule.parse(null).isEmpty());
        assertFalse(CourtesySchedule.parse(" ").covers(at(9, 12, 0)));
    }

    @Test
    void aBadWindowIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CourtesySchedule.parse("MON 18:00-09:30"));
        assertThrows(IllegalArgumentException.class, () -> CourtesySchedule.parse("XYZ 09:00-10:00"));
        assertThrows(IllegalArgumentException.class, () -> CourtesySchedule.parse("MON-FRI"));
    }

    @Test
    void theDetectorFollowsTheClock() {
        ScheduledCourtesyDetector office = new ScheduledCourtesyDetector(OFFICE,
                Clock.fixed(at(9, 11, 0).toInstant(), IST));
        assertEquals(Mode.COURTESY, office.mode());
        ScheduledCourtesyDetector night = new ScheduledCourtesyDetector(OFFICE,
                Clock.fixed(at(9, 23, 0).toInstant(), IST));
        assertEquals(Mode.NORMAL, night.mode());
    }

    @Test
    void theZoneDecidesTheHour() {
        ScheduledCourtesyDetector utc = new ScheduledCourtesyDetector(OFFICE,
                Clock.fixed(at(9, 11, 0).toInstant(), ZoneId.of("UTC")));
        assertEquals(Mode.NORMAL, utc.mode(), "11:00 IST is 05:30 UTC");
    }
}
