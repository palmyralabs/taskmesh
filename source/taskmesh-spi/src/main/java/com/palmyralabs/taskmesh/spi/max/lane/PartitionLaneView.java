package com.palmyralabs.taskmesh.spi.max.lane;

import java.util.List;

public interface PartitionLaneView {

    int currentPool();

    int maxPool();

    int parkedCount();

    List<PartitionSnapshot> snapshot();
}
