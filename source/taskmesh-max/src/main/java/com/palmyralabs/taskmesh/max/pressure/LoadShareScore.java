package com.palmyralabs.taskmesh.max.pressure;

import java.util.List;
import java.util.Map;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.max.pressure.CurvedPressureModel.Curve;

/**
 * The other users' share of the source in one block (2026-12-05), the score the usage-mode detector watches.
 *
 * <p>Latency alone cannot tell: the controller holds latency at T whether the other users are many or none, so the
 * reading is the share of the source's load that is not ours:
 * <pre>
 * x  = (body - R) / (T - R)                  how loaded the source is (1 at T)
 * u  = lat(x) - X / l0                       the other users' share of the source at T
 * </pre>
 * {@code lat} a curve (default sqrt: latency rises faster than load), {@code X} this node's documents per second in
 * the block, {@code l0} the documents per second the source gives one node with no other users, at or below T
 * (2026-12-06; was fetches in flight). T is the band's midpoint.
 *
 * <p>Which l0, decided once per block by {@link #update}:
 * <ul>
 * <li>more than one live node: the calibrated l0 shared out, {@code l0 / nodes}; none calibrated: no l0 (NaN, the mode
 * holds). The observed l0 is kept, neither raised nor used;</li>
 * <li>one node, calibrated ({@link PressureBand#l0()} above 0): the calibrated l0; the observed one is not computed;</li>
 * <li>one node, not calibrated: the observed l0, the lowest documents per second of the newest three blocks when all
 * three ran at or below T; only ever raised; NaN until first set.</li>
 * </ul>
 */
public final class LoadShareScore {

    /** Where the l0 in use came from. */
    public enum Source { CALIBRATED, CALIBRATED_SHARED, OBSERVED, NONE }

    static final int OBSERVED_BLOCKS = 3;

    private final Curve lat;
    private double l0Observed;
    private double l0 = Double.NaN;
    private Source source = Source.NONE;

    /** Keys: lat. */
    public LoadShareScore(String spec) {
        Map<String, String> kv = CurvedPressureModel.Settings.keys(spec);
        if (kv.containsKey("l0")) {
            throw new IllegalArgumentException("the usage key l0 was removed (2026-12-06): a partition's calibrated l0"
                    + " comes with its band (edms_source.l0)");
        }
        this.lat = Curve.parse(kv.getOrDefault("lat", "sqrt:0:1"));
    }

    static double midpoint(PressureBand band) {
        return (band.low() + band.high()) / 2.0;
    }

    /**
     * Once per block, before the score is read: picks this block's l0. {@code recent} the newest blocks, oldest first,
     * the block just closed last; {@code liveNodes} the cluster's live nodes (1 or less: this node alone).
     */
    public void update(List<UsageModeDetector.Block> recent, PressureBand band, int liveNodes) {
        update(recent, band, liveNodes, false);
    }

    /** As {@link #update(List, PressureBand, int)}; {@code hold}: the observed l0 is not raised (in OVERCLOCK). */
    public void update(List<UsageModeDetector.Block> recent, PressureBand band, int liveNodes, boolean hold) {
        double calibrated = band.l0();
        if (liveNodes > 1) {
            l0 = calibrated > 0 ? calibrated / liveNodes : Double.NaN;
            source = calibrated > 0 ? Source.CALIBRATED_SHARED : Source.NONE;
            return;
        }
        if (calibrated > 0) {
            l0 = calibrated;
            source = Source.CALIBRATED;
            return;
        }
        if (!hold) {
            observe(recent, band);
        }
        l0 = l0Observed > 0 ? l0Observed : Double.NaN;
        source = l0Observed > 0 ? Source.OBSERVED : Source.NONE;
    }

    private void observe(List<UsageModeDetector.Block> recent, PressureBand band) {
        if (recent.size() < OBSERVED_BLOCKS) {
            return;
        }
        double t = midpoint(band);
        double sustained = Double.POSITIVE_INFINITY;
        for (UsageModeDetector.Block b : recent.subList(recent.size() - OBSERVED_BLOCKS, recent.size())) {
            if (!(b.body() <= t) || !(b.docsPerSecond() > 0) || Double.isInfinite(b.docsPerSecond())) {
                return;
            }
            sustained = Math.min(sustained, b.docsPerSecond());
        }
        if (sustained > l0Observed) {
            l0Observed = sustained;
        }
    }

    /** The l0 this block is read against; NaN when there is none. */
    public double l0() {
        return l0;
    }

    public Source source() {
        return source;
    }

    /** The observed l0 (0 until first set), kept whether or not it is in use. */
    public double observed() {
        return l0Observed;
    }

    /** One block's u, or NaN when it cannot be read (no l0, no body, a band without room below T). */
    public double of(double body, double docsPerSecond, PressureBand band) {
        double t = midpoint(band);
        if (!(l0 > 0) || Double.isNaN(body) || Double.isNaN(docsPerSecond) || t <= band.low()) {
            return Double.NaN;
        }
        double x = Math.max(0, (body - band.low()) / (t - band.low()));
        return lat.extended(x) - docsPerSecond / l0;
    }
}
