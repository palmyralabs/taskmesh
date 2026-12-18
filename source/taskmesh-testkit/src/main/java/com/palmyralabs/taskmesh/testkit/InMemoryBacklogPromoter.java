/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.BacklogPromoter;
import com.palmyralabs.taskmesh.api.TaskRef;

import java.time.Instant;

public class InMemoryBacklogPromoter implements BacklogPromoter {

    @Override
    public void onEnqueue(TaskRef taskRef, String nodeId) {
    }

    @Override
    public int promote(String taskType, Instant now, int limit) {
        return 0;
    }
}
