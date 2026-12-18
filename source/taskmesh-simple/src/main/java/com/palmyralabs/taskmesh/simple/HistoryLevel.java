/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.api.HistoryEventType;

import java.util.EnumSet;
import java.util.Set;

public enum HistoryLevel {

    MINIMAL(EnumSet.of(HistoryEventType.COMPLETED, HistoryEventType.FAILED, HistoryEventType.RETRIED)),

    STANDARD(EnumSet.of(HistoryEventType.STARTED, HistoryEventType.COMPLETED, HistoryEventType.FAILED,
            HistoryEventType.RETRIED, HistoryEventType.OWNERSHIP_LOST, HistoryEventType.PAUSED,
            HistoryEventType.YIELDED)),

    VERBOSE(EnumSet.allOf(HistoryEventType.class));

    private final Set<HistoryEventType> recorded;

    HistoryLevel(Set<HistoryEventType> recorded) {
        this.recorded = recorded;
    }

    boolean records(HistoryEventType type) {
        return recorded.contains(type);
    }
}
