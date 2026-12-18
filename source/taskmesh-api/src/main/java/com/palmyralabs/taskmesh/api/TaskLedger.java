/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.api;

import java.time.Instant;
import java.util.List;

public interface TaskLedger {

    List<TaskRef> pullPending(Instant now, int limit);

    void enqueue(TaskRef taskRef);

    AttemptCounters counters(TaskRef taskRef);

    void rerun(TaskRef taskRef);
}
