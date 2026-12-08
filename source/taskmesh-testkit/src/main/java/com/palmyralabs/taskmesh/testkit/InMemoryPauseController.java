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
