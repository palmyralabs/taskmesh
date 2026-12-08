package com.palmyralabs.taskmesh.api;

public interface PressureController {

    PressureController NONE = new PressureController() {
        @Override
        public void feedback(int value) {
        }

        @Override
        public void error(int value) {
        }

        @Override
        public void failure(int value) {
        }
    };

    void feedback(int value);

    void error(int value);

    void failure(int value);
}
