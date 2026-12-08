package com.palmyralabs.taskmesh.max.repository;

import java.time.Instant;
import java.util.List;

public interface TmInFlightOrderedInsert {

    int insertPromotedInOrder(String taskType, List<String> partitionKeys, List<String> taskIds, Instant marker,
            String nodeId, int maxRetries);
}
