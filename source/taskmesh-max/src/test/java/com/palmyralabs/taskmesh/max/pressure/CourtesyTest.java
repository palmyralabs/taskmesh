package com.palmyralabs.taskmesh.max.pressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.max.pressure.UsageModeDetector.Mode;

/** COURTESY (2026-12-06): entered by the tests only below 0.8 x l0, left after 3 consecutive blocks at or below T. */
class CourtesyTest {

    private static final PressureBand BAND = new PressureBand(250, 450, 40);   // R 250, T 350, D 450, l0 40

    private final List<UsageModeDetector.Block> history = new ArrayList<>();

    private Mode feed(CusSrDetector d, double bodyMs, double docsPerSecond) {
        history.add(new UsageModeDetector.Block(0, bodyMs, Double.NaN, Double.NaN, 100, 5, docsPerSecond));
        return d.add(List.copyOf(history.subList(Math.max(0, history.size() - 3), history.size())), BAND, 1);
    }

    private CusSrDetector inCourtesy() {
        CusSrDetector d = new CusSrDetector("");
        for (int i = 0; i < 20 && d.mode() != Mode.COURTESY; i++) {
            feed(d, 600, 8);
        }
        assertEquals(Mode.COURTESY, d.mode(), "users: high latency, our share low");
        return d;
    }

    @Test
    void usersReadCourtesyInOneBlock() {
        CusSrDetector d = new CusSrDetector("");
        assertEquals(Mode.COURTESY, feed(d, 600, 8));
    }

    @Test
    void highLatencyAtOurFullShareIsNotCourtesy() {
        CusSrDetector d = new CusSrDetector("");
        for (int i = 0; i < 30; i++) {
            assertTrue(feed(d, 440, 32) != Mode.COURTESY, "32 docs/s is 0.8 x l0: our own load, block " + i);
        }
    }

    @Test
    void aBlockAtOurFullShareHoldsTheEvidence() {
        CusSrDetector held = new CusSrDetector("");
        int at = 0;
        for (int i = 1; i <= 12 && at == 0; i++) {
            Mode m = i % 2 == 1 ? feed(held, 380, 18) : feed(held, 300, 40);
            at = m == Mode.COURTESY ? i : 0;
        }
        assertTrue(at > 0, "moderate trouble between calm full-share blocks still adds up");
    }

    @Test
    void threeBlocksAtOrBelowTEndCourtesy() {
        CusSrDetector d = inCourtesy();
        assertEquals(Mode.COURTESY, feed(d, 300, 7));
        assertEquals(Mode.COURTESY, feed(d, 350, 7));
        assertEquals(Mode.NORMAL, feed(d, 280, 7));
    }

    @Test
    void aBlockAboveTRestartsTheCount() {
        CusSrDetector d = inCourtesy();
        feed(d, 300, 7);
        feed(d, 300, 7);
        feed(d, 360, 7);
        feed(d, 300, 7);
        assertEquals(Mode.COURTESY, feed(d, 300, 7), "two, a break, two");
        assertEquals(Mode.NORMAL, feed(d, 300, 7));
    }

    @Test
    void theTestsCannotEndCourtesyWhileLatencyStaysAboveT() {
        CusSrDetector d = inCourtesy();
        for (int i = 0; i < 40; i++) {
            assertEquals(Mode.COURTESY, feed(d, 360, 40), "calm score, latency above T, block " + i);
        }
    }

    @Test
    void afterTheExitTheTestsStartAfresh() {
        CusSrDetector d = inCourtesy();
        feed(d, 300, 7);
        feed(d, 300, 7);
        assertEquals(Mode.NORMAL, feed(d, 300, 7));
        assertTrue(d.members().values().stream().allMatch(m -> m == Mode.NORMAL), "both reset: " + d.members());
        assertEquals(Mode.COURTESY, feed(d, 600, 8), "users again: back in one block");
    }
}
