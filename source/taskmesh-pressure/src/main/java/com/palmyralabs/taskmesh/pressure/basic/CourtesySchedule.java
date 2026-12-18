/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.basic;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class CourtesySchedule {

    public static final CourtesySchedule NONE = new CourtesySchedule(List.of());

    private record Window(Set<DayOfWeek> days, LocalTime from, LocalTime to) {

        boolean covers(ZonedDateTime when) {
            LocalTime time = when.toLocalTime();
            return days.contains(when.getDayOfWeek()) && !time.isBefore(from) && time.isBefore(to);
        }
    }

    private final List<Window> windows;

    private CourtesySchedule(List<Window> windows) {
        this.windows = List.copyOf(windows);
    }

    public static CourtesySchedule parse(String text) {
        if (text == null || text.isBlank()) {
            return NONE;
        }
        List<Window> windows = new ArrayList<>();
        for (String part : text.split(",")) {
            windows.add(window(part.trim()));
        }
        return new CourtesySchedule(windows);
    }

    private static Window window(String text) {
        String[] dayAndTime = text.split("\\s+");
        if (dayAndTime.length != 2) {
            throw invalid(text);
        }
        String[] times = dayAndTime[1].split("-");
        if (times.length != 2) {
            throw invalid(text);
        }
        LocalTime from = LocalTime.parse(times[0]);
        LocalTime to = LocalTime.parse(times[1]);
        if (!from.isBefore(to)) {
            throw invalid(text);
        }
        return new Window(days(dayAndTime[0], text), from, to);
    }

    private static Set<DayOfWeek> days(String text, String window) {
        String[] range = text.split("-");
        if (range.length > 2) {
            throw invalid(window);
        }
        DayOfWeek first = day(range[0], window);
        DayOfWeek last = range.length == 2 ? day(range[1], window) : first;
        Set<DayOfWeek> days = EnumSet.of(first);
        for (DayOfWeek day = first; day != last; day = day.plus(1)) {
            days.add(day.plus(1));
        }
        return days;
    }

    private static DayOfWeek day(String text, String window) {
        String name = text.trim().toUpperCase(Locale.ROOT);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day.name().startsWith(name) && name.length() >= 3) {
                return day;
            }
        }
        throw invalid(window);
    }

    private static IllegalArgumentException invalid(String window) {
        return new IllegalArgumentException("taskmesh.pressure.courtesy-schedule: cannot read '" + window
                + "'; expected windows like 'MON-FRI 09:30-18:00, SAT 09:30-13:00'");
    }

    public boolean covers(ZonedDateTime when) {
        return windows.stream().anyMatch(window -> window.covers(when));
    }

    public boolean isEmpty() {
        return windows.isEmpty();
    }
}
