/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.LongToDoubleFunction;
import java.util.function.Supplier;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.api.PressureBands;
import com.palmyralabs.taskmesh.api.PressureSink;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.api.TaskRef;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.spi.max.pressure.PressureSnapshot;
import com.palmyralabs.taskmesh.spi.max.pressure.PressureSnapshotView;
import com.palmyralabs.taskmesh.spi.pressure.BlockReadings;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;
import com.palmyralabs.taskmesh.spi.pressure.PressureDetector;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.ReadingTracker;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.PRESSURE)
public final class PressureEngine implements PressureSink, AutoCloseable, PressureSnapshotView {

    public static final String NODE_KEY = "*";
    static final String MODEL_LOGGER = TaskmeshLoggers.PRESSURE_MODEL;
    static final String MODEL_FORMAT = "v1";
    static final int BLOCKS_FOR_USAGE_DETECTOR = 6;
    private static final Logger MODEL = LoggerFactory.getLogger(MODEL_LOGGER);

    private final RateLimitedLog tickFailures = new RateLimitedLog(log);

    private final ReadingHistorySettings history;
    private final TimerRuleSettings timerRules;
    private final ChannelSettings channels;
    private final SteeredLane lane;
    private final PressureRoles roles;
    private final String nodeId;
    private final CellTimerRules cellTimerRules;
    private final SnapshotBuilder snapshotBuilder;
    private final NodeCeiling nodeCeiling;
    private final Map<Integer, Map<String, PressureCell>> cells = new ConcurrentHashMap<>();
    private final Map<String, SimpleCountTracker> running = new ConcurrentHashMap<>();
    private final Set<Integer> warnedChannels = ConcurrentHashMap.newKeySet();
    private volatile PressureBands bands = PressureBands.NONE;
    private volatile Supplier<Set<String>> held = Set::of;
    private volatile IntSupplier liveNodes = () -> 1;
    private volatile LongSupplier clock = System::nanoTime;
    private ScheduledExecutorService timer;

    private PressureEngine(Builder builder) {
        this.history = builder.history;
        this.timerRules = builder.timerRules;
        this.channels = builder.channels;
        this.lane = builder.lane;
        this.roles = new PressureRoles(builder.readingTrackers, builder.detectors, builder.usageModes,
                builder.adjusters);
        this.nodeId = builder.nodeId;
        this.cellTimerRules = new CellTimerRules(timerRules, history);
        this.snapshotBuilder = new SnapshotBuilder(lane);
        this.nodeCeiling = new NodeCeiling(lane);
        lane.countRunningWith(this::newRunningTracker);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private ReadingHistorySettings history = ReadingHistorySettings.defaults();
        private TimerRuleSettings timerRules = TimerRuleSettings.defaults();
        private ChannelSettings channels;
        private SteeredLane lane;
        private String nodeId;
        private Supplier<? extends ReadingTracker> readingTrackers = () -> ReadingTracker.NONE;
        private Supplier<? extends PressureDetector> detectors = () -> PressureDetector.NONE;
        private Supplier<? extends UsageModeDetector> usageModes = () -> UsageModeDetector.NONE;
        private Supplier<? extends PressureAdjuster> adjusters = () -> PressureAdjuster.NONE;

        private Builder() {
        }

        public Builder readingHistory(ReadingHistorySettings history) {
            this.history = history;
            return this;
        }

        public Builder timerRules(TimerRuleSettings timerRules) {
            this.timerRules = timerRules;
            return this;
        }

        public Builder channels(ChannelSettings channels) {
            this.channels = channels;
            return this;
        }

        public Builder lane(SteeredLane lane) {
            this.lane = lane;
            return this;
        }

        public Builder nodeId(String nodeId) {
            this.nodeId = nodeId;
            return this;
        }

        public Builder readingTrackers(Supplier<? extends ReadingTracker> readingTrackers) {
            this.readingTrackers = readingTrackers;
            return this;
        }

        public Builder detectors(Supplier<? extends PressureDetector> detectors) {
            this.detectors = detectors;
            return this;
        }

        public Builder usageModes(Supplier<? extends UsageModeDetector> usageModes) {
            this.usageModes = usageModes;
            return this;
        }

        public Builder adjusters(Supplier<? extends PressureAdjuster> adjusters) {
            this.adjusters = adjusters;
            return this;
        }

        public PressureEngine build() {
            Objects.requireNonNull(channels, "channels");
            Objects.requireNonNull(lane, "lane");
            Objects.requireNonNull(readingTrackers, "readingTrackers");
            Objects.requireNonNull(detectors, "detectors");
            Objects.requireNonNull(usageModes, "usageModes");
            Objects.requireNonNull(adjusters, "adjusters");
            return new PressureEngine(this);
        }
    }

    private CountListener newRunningTracker(String partitionKey) {
        SimpleCountTracker tracker = new SimpleCountTracker(() -> clock.getAsLong());
        running.put(partitionKey, tracker);
        return tracker;
    }

    private LongToDoubleFunction meanRunningUntil(PressureCell cell) {
        SimpleCountTracker tracker = cell.isPartition() ? running.get(cell.key) : null;
        return tracker == null ? nanos -> Double.NaN : tracker::rollUp;
    }

    public void setBands(PressureBands bands) {
        this.bands = bands == null ? PressureBands.NONE : bands;
    }

    public void setLiveNodes(IntSupplier liveNodes) {
        this.liveNodes = liveNodes == null ? () -> 1 : liveNodes;
    }

    public void setHeld(Supplier<Set<String>> held) {
        this.held = held == null ? Set::of : held;
    }

    void setClock(LongSupplier clock) {
        this.clock = clock;
    }

    public synchronized void start() {
        if (timer != null) {
            return;
        }
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "taskmesh-pressure");
            t.setDaemon(true);
            return t;
        });
        long tick = Math.max(1, timerRules.tickSeconds());
        timer.scheduleWithFixedDelay(() -> {
            try {
                tick(clock.getAsLong());
            } catch (RuntimeException e) {
                tickFailures.warn("pressure tick failed on node {}", nodeId, e);
            }
        }, tick, tick, TimeUnit.SECONDS);
        log.info("pressure feedback started on node {} for channels {}", nodeId, channels.channels());
        log.debug("pressure blocks of {} s, {} slowest readings kept", history.blockSeconds(),
                history.slowestReadingsKept());
        logRoles();
    }

    private void logRoles() {
        List<PressureRoles.Chosen> chosen = roles.chosen();
        String line = "pressure roles: "
                + String.join(", ", chosen.stream().map(PressureRoles.Chosen::describe).toList());
        if (chosen.stream().anyMatch(PressureRoles.Chosen::noOp)) {
            log.warn("{} (a no-op role leaves pressure feedback without effect)", line);
        } else {
            log.debug(line);
        }
    }

    @Override
    public synchronized void close() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
    }

    @Override
    public void record(TaskRef task, int channel, String partitionKey, ReadingType type, int value) {
        ChannelSettings.Channel settings = channels.get(channel);
        if (settings == null) {
            warnOnceAboutUnknownChannel(channel);
            return;
        }
        ChannelSettings.Scope scope = lane.scopeOf(settings.scope());
        String key = scope == ChannelSettings.Scope.NODE ? NODE_KEY : lane.cellKey(partitionKey);
        if (key == null) {
            return;
        }
        long now = clock.getAsLong();
        while (true) {
            PressureCell cell = cell(channel, key, scope);
            if (cell.readings.recordUnlessRetired(type, value, timerRules.failureFloor(band(cell)), now)) {
                return;
            }
        }
    }

    public void tick(long now) {
        Set<String> heldNow = heldNow();
        long blockNanos = blockNanos();
        for (Map<String, PressureCell> channel : cells.values()) {
            for (PressureCell cell : channel.values()) {
                synchronized (cell) {
                    PressureBand band = band(cell);
                    PressureBlock closed = detect(cell, cell.readings.closeIfAged(now, blockNanos,
                            history.minReadingsPerBlock(), meanRunningUntil(cell)));
                    if (closed != null) {
                        onBlock(cell, closed, band, heldNow, now);
                    }
                    act(cell, judgeByTimer(cell, band, heldNow, now), band, now);
                }
            }
        }
        lane.cycle();
    }

    public int ceiling() {
        return nodeCeiling.value();
    }

    public List<PressureSnapshot> snapshot() {
        long now = clock.getAsLong();
        Set<String> heldNow = heldNow();
        int nodes = liveNodes();
        List<PressureSnapshot> out = new ArrayList<>();
        for (Map<String, PressureCell> channel : cells.values()) {
            for (PressureCell cell : channel.values()) {
                synchronized (cell) {
                    out.add(snapshotBuilder.of(cell, band(cell), heldNow.contains(cell.key), nodeCeiling.value(), nodes,
                            now));
                }
            }
        }
        out.sort(Comparator.comparingInt(PressureSnapshot::channel).thenComparing(PressureSnapshot::partitionKey));
        return out;
    }

    private static PressureBlock detect(PressureCell cell, BlockReadings readings) {
        if (readings == null) {
            return null;
        }
        PressureBlock block = cell.detector.detect(readings);
        if (block != null) {
            cell.addBlock(block);
        }
        return block;
    }

    private void onBlock(PressureCell cell, PressureBlock block, PressureBand band, Set<String> heldNow, long now) {
        List<UsageModeDetector.Block> recent = blocksForUsageDetector(cell);
        if (!recent.isEmpty()) {
            UsageModeDetector.Mode before = cell.usage.mode();
            cell.usage.add(recent, band, liveNodes());
            reportModeChange(cell, before, cell.usage.mode());
        }
        if (cell.isPartition() && heldNow.contains(cell.key)) {
            cell.enter(CellState.HELD);
            traceModel(cell, block, band, "held", 0, current(cell));
            return;
        }
        double cap = timerRules.failureFloor(band);
        boolean failing = timerRules.isFailing(block);
        cell.freshBlock(block.tail());
        PressureView view = new PressureView(Math.min(block.body(), cap), band, failing, block.number(), block.tail(),
                !cell.isPartition() || lane.saturated(cell.key), cell.usage.mode(), block.meanRunning(),
                block.readingsPerSecond(), cell.usage.l0(), liveNodes());
        int step = cell.adjuster.step(view, current(cell));
        String rule = step == 0 ? null : cell.adjuster.rule();
        int before = current(cell);
        String reason = step == 0 ? "hold" : failing ? "failing" : rule != null ? rule : step < 0 ? "cut" : "grow";
        apply(cell, step, reason, now, block.body(), band);
        if (step > 0 && cell.isPartition() && current(cell) == before) {
            cell.adjuster.refused();
            cell.countStep("refused");
        }
        traceModel(cell, block, band, reason, step, before);
    }

    private void reportModeChange(PressureCell cell, UsageModeDetector.Mode before, UsageModeDetector.Mode after) {
        if (before == after) {
            return;
        }
        if (cell.isNode()) {
            log.info("node {} channel {}: usage mode {} -> {}", nodeId, cell.channel, before, after);
            return;
        }
        log.info("partition {} channel {}: usage mode {} -> {} on node {}", cell.key, cell.channel, before, after,
                nodeId);
    }

    private void traceModel(PressureCell cell, PressureBlock block, PressureBand band, String rule, int step,
            int threads) {
        if (!MODEL.isTraceEnabled()) {
            return;
        }
        MODEL.trace(String.join(",", MODEL_FORMAT, String.valueOf(System.currentTimeMillis()), nodeId,
                String.valueOf(cell.channel), cell.key, String.valueOf(block.number()), cell.usage.mode().name(),
                String.valueOf(threads), csv(block.meanRunning()), csv(block.body()), csv(block.tail()),
                csv(block.readingsPerSecond()), String.valueOf(block.readings()), String.valueOf(band.low()),
                String.valueOf(band.high()), csv(cell.usage.l0()), rule, String.valueOf(step),
                String.valueOf(current(cell))));
    }

    private static String csv(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "";
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private CellTimerRules.Verdict judgeByTimer(PressureCell cell, PressureBand band, Set<String> heldNow, long now) {
        if (cell.isPartition()) {
            return cellTimerRules.partitionRules(cell, band, heldNow.contains(cell.key), lane.active(cell.key), now);
        }
        return cellTimerRules.nodeRules(cell, lane.activeTotal(), now);
    }

    private void act(PressureCell cell, CellTimerRules.Verdict verdict, PressureBand band, long now) {
        switch (verdict) {
        case CUT_SILENT -> failCut(cell, band, "silent", now);
        case CUT_STALE_LOW -> failCut(cell, band, "stale-low", now);
        case FORGET -> forget(cell);
        case NOTHING -> {
        }
        }
    }

    private void forget(PressureCell cell) {
        cells.get(cell.channel).remove(cell.key, cell);
        cell.retire();
        SimpleCountTracker tracker = cell.isPartition() ? running.get(cell.key) : null;
        if (lane.forget(cell.key) && tracker != null) {
            running.remove(cell.key, tracker);
        }
    }

    private int current(PressureCell cell) {
        return cell.isPartition() ? lane.allotment(cell.key) : nodeCeiling.threads();
    }

    private void apply(PressureCell cell, int step, String reason, long now, double newest, PressureBand band) {
        if (step == 0) {
            return;
        }
        int before = current(cell);
        if (cell.isPartition()) {
            lane.stepAllotment(cell.key, step);
        } else if (!nodeCeiling.step(before, step)) {
            return;
        }
        cell.recordStep(step, reason, now);
        log.debug("pressure {}/{} {} {} {} -> {} (body {}, tail {}, band {})", cell.channel, cell.key, reason,
                cell.isNode() ? "ceiling" : "allotment", before,
                cell.isNode() ? nodeCeiling.describe() : String.valueOf(lane.allotment(cell.key)), Math.round(newest),
                Double.isNaN(cell.lastTail()) ? "-" : String.valueOf(Math.round(cell.lastTail())), band);
    }

    private void failCut(PressureCell cell, PressureBand band, String reason, long now) {
        int cap = timerRules.failureFloor(band);
        int step = cell.adjuster.step(new PressureView(cap, band, true, 0), current(cell));
        apply(cell, step, reason, now, cap, band);
    }

    private PressureCell cell(int channel, String key, ChannelSettings.Scope scope) {
        return cells.computeIfAbsent(channel, k -> new ConcurrentHashMap<>()).computeIfAbsent(key,
                k -> new PressureCell(channel, key, scope, history, roles));
    }

    private PressureBand band(PressureCell cell) {
        PressureBand own = null;
        try {
            own = bands.band(cell.channel, cell.isNode() ? null : cell.key);
        } catch (RuntimeException e) {
            log.debug("PressureBands failed for {}/{}; using the configured band", cell.channel, cell.key, e);
        }
        return own != null ? own : channels.get(cell.channel).band();
    }

    private long blockNanos() {
        return Math.max(TimeUnit.MILLISECONDS.toNanos(500),
                TimeUnit.SECONDS.toNanos(Math.max(1, history.blockSeconds()))
                        - TimeUnit.SECONDS.toNanos(Math.max(1, timerRules.tickSeconds())) / 2);
    }

    private void warnOnceAboutUnknownChannel(int channel) {
        if (warnedChannels.add(channel)) {
            log.warn("pressure channel {} is not configured (taskmesh.pressure.channels): its readings are dropped",
                    channel);
        }
    }

    private Set<String> heldNow() {
        try {
            Set<String> now = held.get();
            return now == null ? Set.of() : now;
        } catch (RuntimeException e) {
            return Set.of();
        }
    }

    private int liveNodes() {
        try {
            return Math.max(1, liveNodes.getAsInt());
        } catch (RuntimeException e) {
            log.debug("live-node count failed; using 1", e);
            return 1;
        }
    }

    private static List<UsageModeDetector.Block> blocksForUsageDetector(PressureCell cell) {
        List<PressureBlock> kept = cell.newestBlocks(BLOCKS_FOR_USAGE_DETECTOR + 1);
        List<UsageModeDetector.Block> out = new ArrayList<>(kept.size());
        for (int i = Math.max(0, kept.size() - BLOCKS_FOR_USAGE_DETECTOR); i < kept.size(); i++) {
            PressureBlock block = kept.get(i);
            double seconds = i == 0 ? Double.NaN : (block.closedAtNanos() - kept.get(i - 1).closedAtNanos()) / 1e9;
            out.add(new UsageModeDetector.Block(block.body(), block.p95(), block.tail(), block.readings(), seconds,
                    seconds > 0 ? block.readings() / seconds : Double.NaN));
        }
        return out;
    }
}
