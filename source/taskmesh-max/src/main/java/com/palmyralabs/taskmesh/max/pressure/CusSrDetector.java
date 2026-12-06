package com.palmyralabs.taskmesh.max.pressure;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;

/**
 * {@code kind=cussr}, the usage-mode detector (2026-12-05; chosen over a sine-aged window with fixed or curved
 * hold, p95/p99 tail scoring, EWMA, an HMM, and each test alone): CUSUM and Shiryaev-Roberts
 * ({@link ChangePointDetector}) on the same blocks, combined by a fixed
 * rule that leans to the safe side (2026-12-05): COURTESY when either reads it (slowing down is safe), OVERCLOCK only
 * when both read it (speeding up is the risk), else NORMAL. The rule is not configurable; the spec's keys (the
 * levels, thresholds) go to both tests, and both read one {@link LoadShareScore}, whose l0 is picked once per block.
 *
 * <p>Replayed over 25-minute runs with 5-minute phases (wide band 250-450): users' export COURTESY 97%, 10 s after it
 * began; back to NORMAL 10 s after it ended; users gone OVERCLOCK 97% within 10 s; a source 1.3x slower COURTESY 86%
 * (CUSUM alone 69%, Shiryaev-Roberts alone 66%), 1.5x slower 97%; 4-6 mode changes per 25 minutes (12 runs at 64
 * threads, confirmed on 6 at 128 threads). Live and replayed modes agree within one block.
 */
public final class CusSrDetector implements UsageModeDetector {

    private final LoadShareScore share;
    private final UsageModeDetector cusum;
    private final UsageModeDetector sr;
    private Mode mode = Mode.NORMAL;

    public CusSrDetector(String spec) {
        this.share = new LoadShareScore(spec);
        this.cusum = new ChangePointDetector(ChangePointDetector.Settings.parse(spec, false), share);
        this.sr = new ChangePointDetector(ChangePointDetector.Settings.parse(spec, true), share);
    }

    /** The fixed rule: either one for COURTESY, both for OVERCLOCK. */
    static Mode combine(Mode a, Mode b) {
        if (a == Mode.COURTESY || b == Mode.COURTESY) {
            return Mode.COURTESY;
        }
        return a == Mode.OVERCLOCK && b == Mode.OVERCLOCK ? Mode.OVERCLOCK : Mode.NORMAL;
    }

    /** One block alone, on a single node. */
    @Override
    public Mode add(Block block, PressureBand band) {
        return add(List.of(block), band, 1);
    }

    @Override
    public Mode add(List<Block> recent, PressureBand band, int liveNodes) {
        share.update(recent, band, liveNodes);
        if (Double.isNaN(share.l0())) {
            reset();
            return mode;
        }
        Block block = recent.get(recent.size() - 1);
        mode = combine(cusum.add(block, band), sr.add(block, band));
        return mode;
    }

    /** No l0 for this block: NORMAL, as without detection (2026-12-06: a held mode could stay COURTESY for good). */
    @Override
    public void reset() {
        cusum.reset();
        sr.reset();
        mode = Mode.NORMAL;
    }

    @Override
    public double l0() {
        return share.l0();
    }

    @Override
    public String l0Source() {
        return share.source().name();
    }

    @Override
    public Mode mode() {
        return mode;
    }

    /** The block's load-share score u (both tests read the same). */
    @Override
    public double score() {
        return cusum.score();
    }

    @Override
    public Map<String, Mode> members() {
        Map<String, Mode> out = new LinkedHashMap<>();
        out.put("cusum", cusum.mode());
        out.put("sr", sr.mode());
        return out;
    }
}
