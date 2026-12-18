package com.palmyralabs.taskmesh.pressure;

public interface CountListener {

    CountListener NONE = new CountListener() {

        @Override
        public void onChanged(int count) {
        }

        @Override
        public void onChanged(int count, long nanos) {
        }
    };

    void onChanged(int count);

    void onChanged(int count, long nanos);
}
