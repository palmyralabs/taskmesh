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
 * <p>Leaving OVERCLOCK (2026-12-06): the tests only enter it. Once in, it ends on either of two runs of
 * {@link #EXIT_BLOCKS} consecutive blocks: our documents per second at or below l0 (the lifted target
 * does not pay, or users came back; an observed l0 is not raised in OVERCLOCK), or the body above D. Then NORMAL, and both tests start afresh. The lifted
 * target raises latency on purpose, so the tests' own reading cannot end it.
 *
 * <p>Leaving COURTESY (2026-12-06): likewise only on {@link #EXIT_BLOCKS} consecutive blocks with the body at or below
 * T; our own rate cannot show it, as COURTESY holds our threads low. Then NORMAL, both tests afresh.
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
    static final int EXIT_BLOCKS = 3;

    private Mode mode = Mode.NORMAL;
    private int atOrBelowL0;
    private int aboveD;
    private int atOrBelowT;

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
        share.update(recent, band, liveNodes, mode == Mode.OVERCLOCK);
        if (Double.isNaN(share.l0())) {
            reset();
            return mode;
        }
        Block block = recent.get(recent.size() - 1);
        Mode read = combine(cusum.add(block, band), sr.add(block, band));
        if (mode == Mode.OVERCLOCK) {
            atOrBelowL0 = block.docsPerSecond() <= share.l0() ? atOrBelowL0 + 1 : 0;
            aboveD = block.body() > band.high() ? aboveD + 1 : 0;
            if (atOrBelowL0 >= EXIT_BLOCKS || aboveD >= EXIT_BLOCKS) {
                reset();
            }
            return mode;
        }
        if (mode == Mode.COURTESY) {
            atOrBelowT = block.body() <= LoadShareScore.midpoint(band) ? atOrBelowT + 1 : 0;
            if (atOrBelowT >= EXIT_BLOCKS) {
                reset();
            }
            return mode;
        }
        mode = read;
        atOrBelowL0 = 0;
        aboveD = 0;
        atOrBelowT = 0;
        return mode;
    }

    /** NORMAL, both tests afresh: no l0 for this block (a held mode could stay COURTESY for good), or a mode ended. */
    @Override
    public void reset() {
        cusum.reset();
        sr.reset();
        mode = Mode.NORMAL;
        atOrBelowL0 = 0;
        aboveD = 0;
        atOrBelowT = 0;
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
