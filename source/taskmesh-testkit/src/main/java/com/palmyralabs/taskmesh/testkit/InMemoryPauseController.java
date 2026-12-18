/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.PauseController;

public class InMemoryPauseController implements PauseController {

    private volatile boolean pauseRequested = false;

    @Override
    public boolean isPauseRequested() {
        return pauseRequested;
    }

    @Override
    public void requestPause() {
        pauseRequested = true;
    }

    @Override
    public void resume() {
        pauseRequested = false;
    }
}
