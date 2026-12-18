/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.api.ReadingType;
import com.palmyralabs.taskmesh.premium.CusSrDetector;
import com.palmyralabs.taskmesh.premium.PremiumAdjusters;
import com.palmyralabs.taskmesh.spi.max.pressure.PressureSnapshot;
import com.palmyralabs.taskmesh.spi.pressure.PressureAdjuster;
import com.palmyralabs.taskmesh.spi.pressure.PressureView;
import com.palmyralabs.taskmesh.spi.pressure.UsageModeDetector;

class PressureEngineTest {

    static final class FakeLane implements SteeredLane {
        final Map<String, Integer> allotments = new HashMap<>();
        final Map<String, Integer> active = new HashMap<>();
        int pool = 16;
        int maxPool = 64;
        int ceiling = Integer.MAX_VALUE;
        int cycles;
        final List<String> forgotten = new ArrayList<>();
        final Map<String, CountListener> running = new HashMap<>();
        Function<String, CountListener> runningListeners = key -> CountListener.NONE;

        @Override
        public boolean forget(String key) {
            forgotten.add(key);
            running.remove(key);
            return true;
        }

        @Override
        public void countRunningWith(Function<String, CountListener> listeners) {
            runningListeners = listeners;
        }

        CountListener running(String key) {
            return running.computeIfAbsent(key, runningListeners);
        }

        @Override
        public int allotment(String key) {
            return allotments.getOrDefault(key, 4);
        }

        @Override
        public int active(String key) {
            return active.getOrDefault(key, 0);
        }

        @Override
        public int activeTotal() {
            return active.values().stream().mapToInt(Integer::intValue).sum();
        }

        @Override
        public int currentPool() {
            return pool;
        }

        @Override
        public int maxPool() {
            return maxPool;
        }

        @Override
        public int minAllotment() {
            return 2;
        }

        @Override
        public void stepAllotment(String key, int step) {
            allotments.put(key, Math.max(2, allotment(key) + step));
        }

        @Override
        public void setCeiling(int ceiling) {
            this.ceiling = ceiling;
            if (ceiling < pool) {
                pool = ceiling;
            }
        }

        @Override
        public void cycle() {
            cycles++;
        }
    }

    private static final long S = TimeUnit.SECONDS.toNanos(1);

    private FakeLane lane;
    private PressureEngine engine;
    private long now;
    private final Set<String> held = new HashSet<>();

    @BeforeEach
    void setUp() {
        lane = new FakeLane();
        engine = latencyEngine(PremiumAdjusters::reflex);
        now = 1_000 * S;
        engine.setClock(() -> now);
        engine.setHeld(() -> held);
        lane.active.put("905", 4);
    }

    private PressureEngine latencyEngine(Supplier<? extends PressureAdjuster> adjusters) {
        return PressureEngine.builder().channels(ChannelSettings.defaults()).lane(lane).nodeId("n1")
                .readingTrackers(() -> new BoundedReadingTracker(ReadingHistorySettings.defaults()))
                .detectors(LatencyPressureDetector::new).usageModes(CusSrDetector::new).adjusters(adjusters).build();
    }

    private void block(String key, int value) {
        for (int i = 0; i < 32; i++) {
            engine.record(null, 1, key, ReadingType.SUCCESS, value);
        }
        closeBlock();
    }

    @Test
    void withNoRolesTheEngineNeverSteps() {
        PressureEngine bare = PressureEngine.builder().channels(ChannelSettings.defaults()).lane(lane).nodeId("n1")
                .build();
        bare.setClock(() -> now);
        for (int b = 0; b < 12; b++) {
            for (int i = 0; i < 32; i++) {
                bare.record(null, 1, "905", ReadingType.SUCCESS, 900);
            }
            now += 5 * S;
            bare.tick(now);
        }
        assertEquals(4, lane.allotment("905"), "no tracker, detector or adjuster: the allotment is left alone");
    }

    @Test
    void eachCellGetsItsOwnRoleInstances() {
        List<PressureAdjuster> made = new ArrayList<>();
        PressureEngine counted = latencyEngine(() -> {
            PressureAdjuster adjuster = PremiumAdjusters.reflex();
            made.add(adjuster);
            return adjuster;
        });
        counted.setClock(() -> now);
        counted.record(null, 1, "905", ReadingType.SUCCESS, 300);
        counted.record(null, 1, "906", ReadingType.SUCCESS, 300);
        counted.record(null, 1, "905", ReadingType.SUCCESS, 300);
        assertEquals(2, made.size(), "one adjuster per partition");
    }

    private void closeBlock() {
        now += 5 * S;
        engine.tick(now);
    }

    private PressureSnapshot snap(int channel, String key) {
        return engine.snapshot().stream().filter(s -> s.channel() == channel && s.partitionKey().equals(key))
                .findFirst().orElseThrow();
    }

    @Test
    void everyClosedBlockWritesOneModelLineWhenTracingIsOn() {
        ch.qos.logback.classic.Logger model = (ch.qos.logback.classic.Logger) LoggerFactory
                .getLogger(PressureEngine.MODEL_LOGGER);
        ListAppender<ILoggingEvent> lines = new ListAppender<>();
        lines.start();
        model.addAppender(lines);
        Level before = model.getLevel();
        model.setLevel(Level.TRACE);
        try {
            block("905", 300);
            block("905", 300);
        } finally {
            model.setLevel(before);
            model.detachAppender(lines);
        }
        List<String> fiveOhFive = lines.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(line -> line.contains(",905,")).toList();
        assertEquals(2, fiveOhFive.size(), "one line per block, steps or not: " + fiveOhFive);
        String[] columns = fiveOhFive.get(0).split(",", -1);
        assertEquals(19, columns.length, fiveOhFive.get(0));
        assertEquals(PressureEngine.MODEL_FORMAT, columns[0]);
        assertEquals("n1", columns[2]);
        assertEquals("905", columns[4]);
        assertEquals("300", columns[9]);
    }

    @Test
    void workersRecordWhileTheTickIsStillDeciding() throws Exception {
        CountDownLatch deciding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        PressureAdjuster slowAdjuster = new PressureAdjuster() {
            @Override
            public int step(PressureView view, int current) {
                deciding.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 0;
            }

            @Override
            public double target(PressureBand band, UsageModeDetector.Mode mode) {
                return band.midpoint();
            }
        };
        PressureEngine slow = latencyEngine(() -> slowAdjuster);
        slow.setClock(() -> now);
        slow.setHeld(() -> held);
        for (int i = 0; i < 32; i++) {
            slow.record(null, 1, "905", ReadingType.SUCCESS, 300);
        }
        now += 5 * S;
        long closeAt = now;
        Thread tick = new Thread(() -> slow.tick(closeAt));
        tick.start();
        assertTrue(deciding.await(5, TimeUnit.SECONDS), "the tick reached the model");
        CompletableFuture<Void> recorded = CompletableFuture
                .runAsync(() -> slow.record(null, 1, "905", ReadingType.SUCCESS, 300));
        recorded.get(2, TimeUnit.SECONDS);
        release.countDown();
        tick.join(5_000);
        PressureSnapshot cell = slow.snapshot().stream().filter(s -> s.partitionKey().equals("905")).findFirst()
                .orElseThrow();
        assertEquals(33, cell.readings());
        assertEquals(1, cell.openReadings(), "the reading made during the decision waits for the next block");
    }

    @Test
    void theDefaultsAreTheTunedOnes() {
        ReadingHistorySettings history = ReadingHistorySettings.defaults();
        assertEquals(256, history.slowestReadingsKept(), "the 256 slowest readings kept");
        assertEquals(5, history.blockSeconds(), "a block closes every 5 s, by time only");
        assertEquals(32, history.blocksKept());
        assertEquals(1, TimerRuleSettings.defaults().tickSeconds());
    }

    @Test
    void aFullBlockIsActedOnAtOnce() {
        block("905", 600);
        assertTrue(lane.allotment("905") < 4, "past high: cut at once: " + lane.allotment("905"));
        assertEquals("FRESH", snap(1, "905").state());
        assertTrue(snap(1, "905").lastReason().startsWith("cut"), snap(1, "905").lastReason());
    }

    @Test
    void aSlowBlockClosesOnTheTimerWithEnoughReadings() {
        for (int i = 0; i < 8; i++) {
            engine.record(null, 1, "905", ReadingType.SUCCESS, 600);
        }
        assertEquals(4, lane.allotment("905"));
        now += 6 * S;
        engine.tick(now);
        assertEquals(2, lane.allotment("905"));
        assertEquals(1, lane.cycles);
    }

    @Test
    void growthWaitsOutTheSettleAfterACut() {
        lane.allotments.put("905", 10);
        block("905", 600);
        int cut = lane.allotment("905");
        assertTrue(cut < 10, "cut: " + cut);
        block("905", 200);
        block("905", 200);
        assertEquals(cut, lane.allotment("905"), "no growth within the settle");
        for (int i = 0; i < 20 && lane.allotment("905") == cut; i++) {
            block("905", 200);
        }
        assertTrue(lane.allotment("905") > cut, "grows after the settle: " + lane.allotment("905"));
    }

    @Test
    void growthIsPacedInBlocks() {
        lane.allotments.put("905", 4);
        int steps = 0;
        for (int i = 0; i < 12; i++) {
            int before = lane.allotment("905");
            block("905", 300);
            steps += lane.allotment("905") > before ? 1 : 0;
        }
        assertTrue(lane.allotment("905") > 4, "grows: " + lane.allotment("905"));
        assertTrue(steps <= 6, "at most one step every 2 blocks: " + steps);
    }

    @Test
    void failuresAreFlooredAndAFailingBlockCutsInProportion() {
        lane.allotments.put("905", 14);
        for (int i = 0; i < 115; i++) {
            engine.record(null, 1, "905", ReadingType.SUCCESS, 300);
        }
        for (int i = 0; i < 13; i++) {
            engine.record(null, 1, "905", ReadingType.FAILURE, 5);
        }
        closeBlock();
        assertEquals("failing", snap(1, "905").lastReason());
        assertTrue(lane.allotment("905") < 14);
        assertTrue(snap(1, "905").failureShare() >= 0.10);
    }

    @Test
    void errorsAreCountedNotFailing() {
        for (int i = 0; i < 128; i++) {
            engine.record(null, 1, "905", i < 64 ? ReadingType.ERROR : ReadingType.SUCCESS, 340);
        }
        closeBlock();
        PressureSnapshot s = snap(1, "905");
        assertEquals(64, s.newestErrors());
        assertEquals(0.0, s.failureShare());
        assertEquals(4, lane.allotment("905"), "in the hold zone, nothing failing");
    }

    @Test
    void anUndeclaredChannelIsDropped() {
        engine.record(null, 7, "905", ReadingType.SUCCESS, 1);
        assertTrue(engine.snapshot().isEmpty());
    }

    @Test
    void theApplicationsBandWinsOverTheConfiguredOne() {
        engine.setBands((ch, key) -> "905".equals(key) ? new PressureBand(500, 900) : null);
        block("905", 700);
        assertEquals(4, lane.allotment("905"), "700 is in 500-900's hold zone (671-704): no cut");
        assertEquals(500, snap(1, "905").bandLow());
    }

    @Test
    void aRunningPartitionSilentFor30sIsCutAsFailing() {
        lane.allotments.put("905", 12);
        block("905", 335);
        now += 31 * S;
        engine.tick(now);
        assertEquals("SILENT", snap(1, "905").state());
        assertTrue(lane.allotment("905") <= 3, "cut at the floor: " + lane.allotment("905"));
    }

    private void silentTicks(int seconds) {
        for (int i = 0; i < seconds; i++) {
            now += S;
            engine.tick(now);
        }
    }

    private int silentCuts(int channel, String key) {
        return snap(channel, key).steps().getOrDefault("silent", 0);
    }

    @Test
    void oneSilentCutPerSilenceEvenWhileTasksKeepRunning() {
        lane.allotments.put("905", 40);
        block("905", 335);
        silentTicks(31);
        int afterCut = lane.allotment("905");
        assertTrue(afterCut < 40 && afterCut > 2, "one failing cut, not to the floor: " + afterCut);
        silentTicks(60);
        assertEquals(1, silentCuts(1, "905"));
        assertEquals(afterCut, lane.allotment("905"), "no further cuts while the same silence lasts");
        assertEquals("SILENT", snap(1, "905").state());
    }

    @Test
    void aReadingReArmsTheSilentCut() {
        lane.allotments.put("905", 40);
        block("905", 335);
        silentTicks(31);
        engine.record(null, 1, "905", ReadingType.SUCCESS, 335);
        silentTicks(31);
        assertEquals(2, silentCuts(1, "905"), "a new silence after a reading is cut once more");
    }

    @Test
    void theNodeCeilingIsCutOncePerSilence() {
        lane.pool = 40;
        for (int i = 0; i < 128; i++) {
            engine.record(null, 2, null, ReadingType.SUCCESS, 150);
        }
        closeBlock();
        silentTicks(31);
        int afterCut = lane.ceiling;
        assertTrue(afterCut < 40, "silent: a ceiling below the pool: " + afterCut);
        silentTicks(60);
        assertEquals(1, silentCuts(2, PressureEngine.NODE_KEY));
        assertEquals(afterCut, lane.ceiling);
    }

    @Test
    void silenceCountsFromTheEndOfAHold() {
        lane.allotments.put("905", 12);
        block("905", 340);
        held.add("905");
        now += 60 * S;
        engine.tick(now);
        assertEquals("HELD", snap(1, "905").state());
        held.clear();
        now += 10 * S;
        engine.tick(now);
        assertEquals(12, lane.allotment("905"), "just resumed: not silent");
    }

    @Test
    void backWithOnlyAFailingPastItStartsLowOnce() {
        lane.allotments.put("905", 12);
        block("905", 2000);
        int afterBlock = lane.allotment("905");
        lane.allotments.put("905", 12);
        lane.active.put("905", 0);
        now += 200 * S;
        engine.tick(now);
        assertEquals("IDLE", snap(1, "905").state());
        lane.active.put("905", 4);
        engine.record(null, 1, "905", ReadingType.SUCCESS, 300);
        engine.tick(now);
        assertEquals("STALE_LOW", snap(1, "905").state());
        int low = lane.allotment("905");
        assertTrue(low < 12, "starts low: " + low + " (after the block " + afterBlock + ")");
        engine.tick(now);
        assertEquals(low, lane.allotment("905"), "only once");
    }

    @Test
    void backWithAHealthyPastItIsNeutral() {
        block("905", 300);
        lane.active.put("905", 0);
        now += 200 * S;
        engine.tick(now);
        lane.active.put("905", 4);
        engine.record(null, 1, "905", ReadingType.SUCCESS, 300);
        engine.tick(now);
        assertEquals("UNMEASURED", snap(1, "905").state());
    }

    @Test
    void eachBlockCarriesTheMeanRunningThreadsOfItsDivision() {
        lane.allotments.put("905", 32);
        CountListener running = lane.running("905");
        running.onChanged(29, now);
        running.onChanged(21, now + 1200 * TimeUnit.MILLISECONDS.toNanos(1));
        running.onChanged(12, now + 3700 * TimeUnit.MILLISECONDS.toNanos(1));
        block("905", 300);
        assertEquals((29 * 1.2 + 21 * 2.5 + 12 * 1.3) / 5, snap(1, "905").meanRunning(), 1e-9);
        block("905", 300);
        assertEquals(12, snap(1, "905").meanRunning(), 1e-9, "the next block starts where the last closed");
    }

    @Test
    void theNodeChannelHasNoRunningMean() {
        lane.running("905").onChanged(8, now);
        for (int i = 0; i < 128; i++) {
            engine.record(null, 2, "905", ReadingType.SUCCESS, 300);
        }
        closeBlock();
        assertTrue(Double.isNaN(snap(2, PressureEngine.NODE_KEY).meanRunning()));
    }

    @Test
    void aForgottenDivisionStopsTrackingAndAReturningOneStartsAFreshTracker() {
        CountListener before = lane.running("905");
        block("905", 600);
        lane.active.put("905", 0);
        now += 16 * 60 * S;
        engine.tick(now);
        CountListener after = lane.running("905");
        assertTrue(before != after, "the lane made a new partition, so a new tracker");
        after.onChanged(6, now);
        block("905", 300);
        assertEquals(6, snap(1, "905").meanRunning(), 1e-9);
    }

    @Test
    void anIdlePartitionIsRemovedAfter15MinutesAndComesBackFresh() {
        block("905", 600);
        assertTrue(!snap(1, "905").steps().isEmpty(), "a cut was counted");
        lane.active.put("905", 0);
        now += 16 * 60 * S;
        engine.tick(now);
        assertTrue(engine.snapshot().stream().noneMatch(s -> s.partitionKey().equals("905")), "the cell is gone");
        assertEquals(List.of("905"), lane.forgotten, "the lane is told once");
        engine.record(null, 1, "905", ReadingType.SUCCESS, 300);
        PressureSnapshot fresh = snap(1, "905");
        assertEquals(1, fresh.readings());
        assertEquals(0, fresh.blocks());
        assertTrue(fresh.steps().isEmpty(), "no step counts carried over");
        assertEquals("-", fresh.lastReason());
        assertEquals("NORMAL", fresh.usageMode());
        assertEquals("NEW", fresh.state());
    }

    @Test
    void manyShortLivedPartitionsDoNotPileUp() {
        for (int i = 0; i < 50; i++) {
            engine.record(null, 1, "k" + i, ReadingType.SUCCESS, 300);
        }
        engine.tick(now);
        assertEquals(50, engine.snapshot().size(), "one cell per partition that sent a reading");
        now += 16 * 60 * S;
        engine.tick(now);
        assertTrue(engine.snapshot().isEmpty(), "every faded partition removed");
        assertEquals(50, lane.forgotten.size());
    }

    @Test
    void theNodeChannelSetsACeilingFromThePoolAndLiftsItWhenHealthy() {
        lane.pool = 16;
        for (int i = 0; i < 128; i++) {
            engine.record(null, 2, null, ReadingType.SUCCESS, 400);
        }
        closeBlock();
        assertTrue(lane.ceiling < 16, "past high: a ceiling below the pool: " + lane.ceiling);
        now += 20 * S;
        for (int b = 0; b < 200 && lane.ceiling != Integer.MAX_VALUE; b++) {
            lane.pool = lane.ceiling;
            for (int i = 0; i < 128; i++) {
                engine.record(null, 2, null, ReadingType.SUCCESS, 80);
            }
            closeBlock();
        }
        assertEquals(Integer.MAX_VALUE, lane.ceiling, "grown back past the max pool: no ceiling");
    }

    @Test
    void readingsOfAHeldPartitionDoNotSteer() {
        held.add("905");
        block("905", 2000);
        assertEquals(4, lane.allotment("905"));
    }
}
