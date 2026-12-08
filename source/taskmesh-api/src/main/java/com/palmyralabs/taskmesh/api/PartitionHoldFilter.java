package com.palmyralabs.taskmesh.api;

import java.util.Set;

@FunctionalInterface
public interface PartitionHoldFilter {

    PartitionHoldFilter NONE = taskType -> Set.of();

    default boolean hasExclusions(String taskType) {
        Set<String> keys = excludedPartitionKeys(taskType);
        return keys != null && !keys.isEmpty();
    }

    Set<String> excludedPartitionKeys(String taskType);
}
