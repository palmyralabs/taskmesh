/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.HistoryEvent;
import com.palmyralabs.taskmesh.api.HistoryWriter;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class InMemoryHistoryWriter implements HistoryWriter {

    private final List<HistoryEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void record(HistoryEvent event) {
        events.add(event);
    }

    public List<HistoryEvent> events() {
        return List.copyOf(events);
    }
}
