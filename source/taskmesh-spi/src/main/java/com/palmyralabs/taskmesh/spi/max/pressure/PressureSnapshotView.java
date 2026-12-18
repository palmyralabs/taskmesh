package com.palmyralabs.taskmesh.spi.max.pressure;

import java.util.List;

public interface PressureSnapshotView {

    List<PressureSnapshot> snapshot();
}
