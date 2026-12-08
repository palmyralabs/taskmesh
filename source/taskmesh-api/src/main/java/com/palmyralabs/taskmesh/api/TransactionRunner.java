package com.palmyralabs.taskmesh.api;

import java.util.function.Supplier;

@FunctionalInterface
public interface TransactionRunner {

    TransactionRunner DIRECT = new TransactionRunner() {
        @Override
        public <T> T call(Supplier<T> work) {
            return work.get();
        }
    };

    <T> T call(Supplier<T> work);
}
