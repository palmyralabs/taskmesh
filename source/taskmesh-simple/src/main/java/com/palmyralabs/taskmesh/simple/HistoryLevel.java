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
