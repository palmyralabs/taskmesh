package com.palmyralabs.taskmesh.max.pressure;

import java.util.List;
import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;

/**
 * Reads how busy the source's other users are, block by block, and names it as a usage mode (2026-12-05). It only
 * observes: nothing steers on it yet. One per channel and partition; not thread-safe (the engine holds the cell).
 * The channel's {@code usage} spec configures it; {@code emgr-calibrate --mode replay} runs it over recorded steer
 * data.
 */
public interface UsageModeDetector {

    /** OVERCLOCK: no other users. NORMAL: ordinary use. COURTESY: the other users are busy. */
    enum Mode { OVERCLOCK, NORMAL, COURTESY }

    /**
     * One closed block as a detector sees it. {@code body}, {@code p95}, {@code p99} in the channel's unit (NaN when
     * the block had too few readings); {@code seconds} the time since the previous block closed (NaN for the first);
     * {@code docsPerSecond} this node's readings per second over the block, {@code readings / seconds} (2026-12-06; was
     * fetches in flight).
     */
    record Block(long atNanos, double body, double p95, double p99, int readings, double seconds, double docsPerSecond) {
    }

    /** Takes one closed block; returns the mode after it. */
    Mode add(Block block, PressureBand band);

    /**
     * Takes the block just closed with the newest blocks before it ({@code recent}, oldest first, that block last) and
     * the cluster's live nodes (2026-12-06); returns the mode after it. Default: the newest block alone.
     */
    default Mode add(List<Block> recent, PressureBand band, int liveNodes) {
        return add(recent.get(recent.size() - 1), band);
    }

    /** Back to NORMAL, forgetting the evidence gathered so far. */
    default void reset() {
    }

    /** The l0 the last block was read against; NaN when none. */
    default double l0() {
        return Double.NaN;
    }

    /** Where that l0 came from: CALIBRATED, CALIBRATED_SHARED, OBSERVED or NONE. */
    default String l0Source() {
        return "NONE";
    }

    Mode mode();

    /** The detector's score after the last block (its meaning is the implementation's); NaN while it cannot say. */
    double score();

    /** For a detector running several side by side: each one's mode by name; empty otherwise. */
    default Map<String, Mode> members() {
        return Map.of();
    }

    /**
     * The detector for a channel's usage spec: {@code kind=cussr} (the only kind, and the default; case ignored).
     * Its keys: lat (the score) and q, n, b, sigma, up, down, fill (the tests); l0 comes with the band.
     */
    static UsageModeDetector of(String spec) {
        Map<String, String> kv = CurvedPressureModel.Settings.keys(spec);
        String kind = kv.getOrDefault("kind", "cussr");
        if (!kind.equalsIgnoreCase("cussr")) {
            throw new IllegalArgumentException("usage kind must be cussr, not '" + kind + "'");
        }
        return new CusSrDetector(spec);
    }
}
