package com.palmyralabs.taskmesh.max.pressure;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.api.TaskRef;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class PressureEngine implements PressureSink, AutoCloseable {

    public static final String NODE_KEY = "*";

    private final ReadingHistorySettings history;
    private final TimerRuleSettings timerRules;
    private final ChannelSettings channels;
    private final SteeredLane lane;
    private final PressureModel model;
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

    public PressureEngine(ReadingHistorySettings history, TimerRuleSettings timerRules, ChannelSettings channels,
            SteeredLane lane, PressureModel model, String nodeId) {
        this.history = history;
        this.timerRules = timerRules;
        this.channels = channels;
        this.lane = lane;
        this.model = model;
        this.nodeId = nodeId;
        this.cellTimerRules = new CellTimerRules(timerRules, history);
        this.snapshotBuilder = new SnapshotBuilder(model, lane);
        this.nodeCeiling = new NodeCeiling(lane);
        lane.countRunningWith(this::newRunningTracker);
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
                log.warn("pressure tick failed", e);
            }
        }, tick, tick, TimeUnit.SECONDS);
        log.info("taskmesh pressure engine on node {}: channels {}, block {} s, {} slowest readings kept", nodeId,
                channels.channels(), history.blockSeconds(), history.slowestReadingsKept());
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
        String key = settings.scope() == ChannelSettings.Scope.NODE ? NODE_KEY : partitionKey;
        if (key == null) {
            return;
        }
        long now = clock.getAsLong();
        while (true) {
            PressureCell cell = cell(channel, key, settings.scope());
            synchronized (cell) {
                if (!cell.isRetired()) {
                    cell.readings.record(type, value, timerRules.failureFloor(band(cell)), now);
                    return;
                }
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
                    BlockSummary closed = cell.readings.closeIfAged(now, blockNanos, history.minReadingsPerBlock(),
                            meanRunningUntil(cell));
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

    private void onBlock(PressureCell cell, BlockSummary block, PressureBand band, Set<String> heldNow, long now) {
        List<UsageModeDetector.Block> recent = blocksForUsageDetector(cell.readings);
        if (!recent.isEmpty()) {
            cell.usage.add(recent, band, liveNodes());
        }
        if (cell.isPartition() && heldNow.contains(cell.key)) {
            cell.enter(CellState.HELD);
            return;
        }
        double cap = timerRules.failureFloor(band);
        boolean failing = timerRules.isFailing(block);
        cell.freshBlock(block.tail());
        PressureView view = new PressureView(Math.min(block.body(), cap), band, failing, block.number(), block.tail(),
                !cell.isPartition() || lane.saturated(cell.key), cell.usage.mode(), block.meanRunning(),
                block.readingsPerSecond());
        int step = model.step(cell.modelKey(), view, current(cell));
        String rule = step == 0 ? null : model.rule(cell.modelKey());
        int before = current(cell);
        apply(cell, step, failing ? "failing" : rule != null ? rule : step < 0 ? "cut" : "grow", now, block.body(),
                band);
        if (step > 0 && cell.isPartition() && current(cell) == before) {
            model.refused(cell.modelKey());
            cell.countStep("refused");
        }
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
        model.forget(cell.modelKey());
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
        log.trace("pressure {}/{} {} {} {} -> {} (body {}, tail {}, band {})", cell.channel, cell.key, reason,
                cell.isNode() ? "ceiling" : "allotment", before,
                cell.isNode() ? nodeCeiling.describe() : String.valueOf(lane.allotment(cell.key)), Math.round(newest),
                Double.isNaN(cell.lastTail()) ? "-" : String.valueOf(Math.round(cell.lastTail())), band);
    }

    private void failCut(PressureCell cell, PressureBand band, String reason, long now) {
        int cap = timerRules.failureFloor(band);
        int step = model.step(cell.modelKey(), new PressureView(cap, band, true, 0), current(cell));
        apply(cell, step, reason, now, cap, band);
    }

    private PressureCell cell(int channel, String key, ChannelSettings.Scope scope) {
        return cells.computeIfAbsent(channel, k -> new ConcurrentHashMap<>()).computeIfAbsent(key,
                k -> new PressureCell(channel, key, scope, history));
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

    private static List<UsageModeDetector.Block> blocksForUsageDetector(ReadingTracker readings) {
        List<BlockSummary> kept = readings.newest(LoadShareScore.OBSERVED_BLOCKS + 1);
        List<UsageModeDetector.Block> out = new ArrayList<>(kept.size());
        for (int i = Math.max(0, kept.size() - LoadShareScore.OBSERVED_BLOCKS); i < kept.size(); i++) {
            BlockSummary block = kept.get(i);
            double seconds = i == 0 ? Double.NaN : (block.closedAtNanos() - kept.get(i - 1).closedAtNanos()) / 1e9;
            out.add(new UsageModeDetector.Block(block.body(), block.p95(), block.tail(), block.readings(), seconds,
                    seconds > 0 ? block.readings() / seconds : Double.NaN));
        }
        return out;
    }
}
