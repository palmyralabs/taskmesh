/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure.starter;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.pressure.ChannelSettings;
import com.palmyralabs.taskmesh.pressure.ReadingHistorySettings;
import com.palmyralabs.taskmesh.pressure.TimerRuleSettings;
import com.palmyralabs.taskmesh.starter.TaskmeshProperties;

public final class PressureSettings {

    private PressureSettings() {
    }

    public static ReadingHistorySettings readingHistory(TaskmeshProperties properties) {
        var set = properties.getPressure().getReadingHistory();
        var defaults = ReadingHistorySettings.defaults();
        return new ReadingHistorySettings(orDefault(set.getBlockSeconds(), defaults.blockSeconds()),
                orDefault(set.getMinReadingsPerBlock(), defaults.minReadingsPerBlock()),
                orDefault(set.getSlowestReadingsKept(), defaults.slowestReadingsKept()),
                orDefault(set.getBlocksKept(), defaults.blocksKept()),
                orDefault(set.getStaleAfterSeconds(), defaults.staleAfterSeconds()));
    }

    public static TimerRuleSettings timerRules(TaskmeshProperties properties) {
        var set = properties.getPressure().getTimerRules();
        var defaults = TimerRuleSettings.defaults();
        return new TimerRuleSettings(orDefault(set.getTickSeconds(), defaults.tickSeconds()),
                orDefault(set.getSilentAfterSeconds(), defaults.silentAfterSeconds()),
                orDefault(set.getForgetAfterMinutes(), defaults.forgetAfterMinutes()),
                orDefault(set.getFailingShare(), defaults.failingShare()),
                orDefault(set.getFailureCountsAsHighTimes(), defaults.failureCountsAsHighTimes()));
    }

    public static ChannelSettings channels(TaskmeshProperties properties) {
        var declared = properties.getPressure().getChannels();
        if (declared.isEmpty()) {
            return ChannelSettings.defaults();
        }
        Map<Integer, ChannelSettings.Channel> channels = new TreeMap<>();
        declared.forEach((number, channel) -> {
            if (channel.getBand() == null || channel.getBand().isBlank()) {
                throw new IllegalArgumentException(
                        "taskmesh.pressure.channels." + number + ".band is required (low-high)");
            }
            var scope = ChannelSettings.Scope.valueOf(
                    (channel.getScope() == null ? "PARTITION" : channel.getScope()).trim().toUpperCase(Locale.ROOT));
            channels.put(number, new ChannelSettings.Channel(scope, PressureBand.parse(channel.getBand())));
        });
        return new ChannelSettings(channels);
    }

    private static int orDefault(Integer set, int defaultValue) {
        return set == null ? defaultValue : set;
    }

    private static double orDefault(Double set, double defaultValue) {
        return set == null ? defaultValue : set;
    }
}
