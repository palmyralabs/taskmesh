/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pressure;

import com.palmyralabs.taskmesh.api.PressureBand;
import com.palmyralabs.taskmesh.spi.pressure.PressureBlock;

final class CellTimerRules {

    enum Verdict {
        NOTHING, CUT_SILENT, CUT_STALE_LOW, FORGET
    }

    private final TimerRuleSettings timerRules;
    private final ReadingHistorySettings history;

    CellTimerRules(TimerRuleSettings timerRules, ReadingHistorySettings history) {
        this.timerRules = timerRules;
        this.history = history;
    }

    Verdict partitionRules(PressureCell cell, PressureBand band, boolean held, int running, long now) {
        if (held) {
            cell.markHeld(now);
            return Verdict.NOTHING;
        }
        if (hasFadedAway(cell, running, now)) {
            return Verdict.FORGET;
        }
        if (cell.latestBlock() == null) {
            return markNotMeasuredYet(cell, running, now);
        }
        if (!isValid(cell.latestBlock(), now, history.staleAfterNanos())) {
            return judgeStaleReadings(cell, band, running, now);
        }
        if (!readingArrivedRecently(cell, now)) {
            return markIdleOrSilent(cell, running, now);
        }
        return Verdict.NOTHING;
    }

    Verdict nodeRules(PressureCell cell, int running, long now) {
        if (tasksRunButNoReadings(cell, running, now)) {
            return cutSilent(cell);
        }
        if (readingArrivedRecently(cell, now)) {
            cell.enter(CellState.FRESH);
        } else if (cell.readings.lastReadingNanos() > 0) {
            cell.enter(CellState.IDLE);
        }
        return Verdict.NOTHING;
    }

    private boolean hasFadedAway(PressureCell cell, int running, long now) {
        long last = cell.readings.lastReadingNanos();
        return running == 0 && last > 0 && now - last > timerRules.forgetAfterNanos();
    }

    private boolean readingArrivedRecently(PressureCell cell, long now) {
        long last = cell.readings.lastReadingNanos();
        return last > 0 && now - last <= timerRules.silentAfterNanos();
    }

    private static long silenceStartedAt(PressureCell cell) {
        return Math.max(cell.readings.lastReadingNanos(), cell.lastHeldNanos());
    }

    private boolean tasksRunButNoReadings(PressureCell cell, int running, long now) {
        long quietFrom = silenceStartedAt(cell);
        return running > 0 && quietFrom > 0 && now - quietFrom > timerRules.silentAfterNanos();
    }

    static boolean isValid(PressureBlock block, long now, long validNanos) {
        return validNanos <= 0 || now - block.closedAtNanos() <= validNanos;
    }

    private boolean lastBlockShowedTrouble(PressureBlock latest, PressureBand band) {
        return latest.body() > band.high() || timerRules.isFailing(latest);
    }

    private static Verdict cutSilent(PressureCell cell) {
        cell.enter(CellState.SILENT);
        return cell.claimSilentCut(silenceStartedAt(cell)) ? Verdict.CUT_SILENT : Verdict.NOTHING;
    }

    private Verdict markNotMeasuredYet(PressureCell cell, int running, long now) {
        if (tasksRunButNoReadings(cell, running, now)) {
            return cutSilent(cell);
        }
        cell.enter(running > 0 || readingArrivedRecently(cell, now) ? CellState.UNMEASURED : CellState.NEW);
        return Verdict.NOTHING;
    }

    private Verdict judgeStaleReadings(PressureCell cell, PressureBand band, int running, long now) {
        if (tasksRunButNoReadings(cell, running, now)) {
            return cutSilent(cell);
        }
        if (running == 0 && !readingArrivedRecently(cell, now)) {
            cell.enter(CellState.IDLE);
            return Verdict.NOTHING;
        }
        if (cell.staleLowApplied()) {
            return Verdict.NOTHING;
        }
        if (lastBlockShowedTrouble(cell.latestBlock(), band)) {
            cell.applyStaleLow();
            return Verdict.CUT_STALE_LOW;
        }
        cell.enter(CellState.UNMEASURED);
        return Verdict.NOTHING;
    }

    private Verdict markIdleOrSilent(PressureCell cell, int running, long now) {
        if (running == 0) {
            cell.enter(CellState.IDLE);
            return Verdict.NOTHING;
        }
        if (tasksRunButNoReadings(cell, running, now)) {
            return cutSilent(cell);
        }
        return Verdict.NOTHING;
    }
}
