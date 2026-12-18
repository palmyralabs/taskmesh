/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;

public record ChannelSettings(Map<Integer, Channel> channels) {

    public enum Scope {
        PARTITION, NODE
    }

    public record Channel(Scope scope, PressureBand band) {
    }

    public static final PressureBand DEFAULT_SOURCE_BAND = new PressureBand(250, 450);
    public static final PressureBand DEFAULT_TARGET_BAND = new PressureBand(100, 250);

    public ChannelSettings {
        channels = Map.copyOf(channels);
    }

    public static ChannelSettings defaults() {
        return new ChannelSettings(Map.of(1, new Channel(Scope.PARTITION, DEFAULT_SOURCE_BAND), 2,
                new Channel(Scope.NODE, DEFAULT_TARGET_BAND)));
    }

    public static ChannelSettings of(int channel, Channel settings) {
        return new ChannelSettings(Map.of(channel, settings));
    }

    public Channel get(int channel) {
        return channels.get(channel);
    }
}
