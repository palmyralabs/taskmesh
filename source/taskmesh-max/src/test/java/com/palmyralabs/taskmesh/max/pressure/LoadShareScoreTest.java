package com.palmyralabs.taskmesh.max.pressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;

class LoadShareScoreTest {

    private static final PressureBand UNCALIBRATED = new PressureBand(250, 450);
    private static final PressureBand CALIBRATED = new PressureBand(250, 450, 240);

    private static UsageModeDetector.Block block(double bodyMs, double docsPerSecond) {
        return new UsageModeDetector.Block(0, bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond);
    }

    private static List<UsageModeDetector.Block> blocks(double... bodyAndRate) {
        List<UsageModeDetector.Block> out = new ArrayList<>();
        for (int i = 0; i < bodyAndRate.length; i += 2) {
            out.add(block(bodyAndRate[i], bodyAndRate[i + 1]));
        }
        return out;
    }

    @Test
    void noL0UntilThreeBlocksAtOrBelowT() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 320, 30), UNCALIBRATED, 1);
        assertTrue(Double.isNaN(s.l0()));
        assertEquals(LoadShareScore.Source.NONE, s.source());
        assertTrue(Double.isNaN(s.of(300, 30, UNCALIBRATED)));
    }

    @Test
    void observedIsTheLowestOfThreeBlocksAtOrBelowT() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 320, 45, 350, 32), UNCALIBRATED, 1);
        assertEquals(30, s.l0());
        assertEquals(LoadShareScore.Source.OBSERVED, s.source());
    }

    @Test
    void aBlockAboveTKeepsTheObservedL0() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 300, 30, 300, 30), UNCALIBRATED, 1);
        s.update(blocks(300, 50, 300, 50, 351, 50), UNCALIBRATED, 1);
        assertEquals(30, s.l0());
        s.update(blocks(300, 50, 300, 50, 300, 50), UNCALIBRATED, 1);
        assertEquals(50, s.l0());
    }

    @Test
    void observedIsNeverLowered() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 300, 30, 300, 30), UNCALIBRATED, 1);
        s.update(blocks(300, 10, 300, 10, 300, 10), UNCALIBRATED, 1);
        assertEquals(30, s.l0());
    }

    @Test
    void calibratedWinsOnASingleNodeAndObservedIsNotComputed() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 300, 30, 300, 30), CALIBRATED, 1);
        assertEquals(240, s.l0());
        assertEquals(LoadShareScore.Source.CALIBRATED, s.source());
        assertEquals(0, s.observed());
    }

    @Test
    void multiNodeSharesTheCalibratedL0() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 300, 30, 300, 30), CALIBRATED, 2);
        assertEquals(120, s.l0());
        assertEquals(LoadShareScore.Source.CALIBRATED_SHARED, s.source());
    }

    @Test
    void multiNodeWithoutCalibrationHasNoL0AndKeepsTheObservedOne() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(300, 30, 300, 30, 300, 30), UNCALIBRATED, 1);
        s.update(blocks(300, 90, 300, 90, 300, 90), UNCALIBRATED, 2);
        assertTrue(Double.isNaN(s.l0()));
        assertEquals(LoadShareScore.Source.NONE, s.source());
        assertEquals(30, s.observed());
        s.update(blocks(400, 5, 400, 5, 400, 5), UNCALIBRATED, 1);
        assertEquals(30, s.l0());
        assertEquals(LoadShareScore.Source.OBSERVED, s.source());
    }

    @Test
    void scoreUsesDocumentsPerSecond() {
        LoadShareScore s = new LoadShareScore("");
        s.update(blocks(350, 240), CALIBRATED, 1);
        assertEquals(1 - 120.0 / 240, s.of(350, 120, CALIBRATED), 1e-9);
    }

    @Test
    void theSpecKeyL0IsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new LoadShareScore("l0=9.3"));
    }

    @Test
    void detectorReadsCourtesyWhenOurShareFallsAtT() {
        CusSrDetector d = new CusSrDetector("");
        List<UsageModeDetector.Block> history = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            history.add(block(350, 40));
            d.add(List.copyOf(history.subList(Math.max(0, history.size() - 3), history.size())), UNCALIBRATED, 1);
        }
        assertTrue(d.mode() != UsageModeDetector.Mode.COURTESY);
        assertEquals(40, d.l0());
        for (int i = 0; i < 12; i++) {
            history.add(block(440, 12));
            d.add(List.copyOf(history.subList(history.size() - 3, history.size())), UNCALIBRATED, 1);
        }
        assertEquals(UsageModeDetector.Mode.COURTESY, d.mode());
        assertEquals("OBSERVED", d.l0Source());
    }

    @Test
    void losingTheL0ReturnsTheModeToNormal() {
        CusSrDetector d = new CusSrDetector("");
        List<UsageModeDetector.Block> history = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            history.add(block(350, 40));
            d.add(List.copyOf(history.subList(Math.max(0, history.size() - 3), history.size())), UNCALIBRATED, 1);
        }
        for (int i = 0; i < 6; i++) {
            history.add(block(440, 12));
            d.add(List.copyOf(history.subList(history.size() - 3, history.size())), UNCALIBRATED, 1);
        }
        assertEquals(UsageModeDetector.Mode.COURTESY, d.mode());
        history.add(block(440, 12));
        d.add(List.copyOf(history.subList(history.size() - 3, history.size())), UNCALIBRATED, 2);
        assertEquals(UsageModeDetector.Mode.NORMAL, d.mode());
        assertEquals("NONE", d.l0Source());
    }
}
