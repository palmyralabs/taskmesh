package com.palmyralabs.taskmesh.spi.pressure;

import java.util.List;
import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;

public interface UsageModeDetector {

    enum Mode {
        OVERCLOCK, NORMAL, COURTESY
    }

    record Block(double body, double p95, double p99, int readings, double seconds, double docsPerSecond) {
    }

    UsageModeDetector NONE = new UsageModeDetector() {

        @Override
        public Mode add(Block block, PressureBand band) {
            return Mode.NORMAL;
        }

        @Override
        public Mode mode() {
            return Mode.NORMAL;
        }

        @Override
        public double score() {
            return Double.NaN;
        }
    };

    Mode add(Block block, PressureBand band);

    default Mode add(List<Block> recent, PressureBand band, int liveNodes) {
        return add(recent.get(recent.size() - 1), band);
    }

    default void reset() {
    }

    default double l0() {
        return Double.NaN;
    }

    default String l0Source() {
        return "NONE";
    }

    Mode mode();

    double score();

    default Map<String, Mode> members() {
        return Map.of();
    }
}
