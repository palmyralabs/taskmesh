/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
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
