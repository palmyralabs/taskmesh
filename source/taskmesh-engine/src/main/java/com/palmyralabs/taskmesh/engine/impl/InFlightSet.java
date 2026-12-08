package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.TaskRef;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

class InFlightSet {

    private final Set<TaskRef> refs = ConcurrentHashMap.newKeySet();

    boolean add(TaskRef taskRef) {
        return refs.add(taskRef);
    }

    void remove(TaskRef taskRef) {
        refs.remove(taskRef);
    }

    boolean contains(TaskRef taskRef) {
        return refs.contains(taskRef);
    }
}
