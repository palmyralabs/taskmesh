/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.standard;

final class TailGuard {

    static final double TAIL_TO_BODY_RATIO = 5;
    static final int TAIL_BLOCKS_BEFORE_CUT = 6;
    static final int TAIL_BLOCKS_IN_A_ROW_BEFORE_CUT = 4;
    static final double TAIL_CUT_SHARE = 0.10;
    static final double LARGEST_TOTAL_TAIL_CUT_SHARE = 0.30;
    static final int BLOCKS_TO_JUDGE_TAIL_CUT = 12;
    static final double TAIL_CUT_MUST_HALVE_TAIL = 0.5;

    private int allotmentWhenTailBegan = -1;
    private int allotmentLeftByTailCuts = -1;
    private int blocksSinceTailCut;
    private int tailBlocksSinceTailCut;
    private int lastTailCut;
    private double tailShareBeforeTailCut;
    private boolean tailIsNotOurs;

    static boolean pulledAway(double tail, double body) {
        return !Double.isNaN(tail) && tail > TAIL_TO_BODY_RATIO * body;
    }

    Step decide(LatencyHistory history, int settledBlocks, int threads) {
        forgetTailIfGone(history);
        if (judgingLastTailCut()) {
            countTailWhileJudging(history);
            if (stillJudging()) {
                return Step.HOLD;
            }
            stopJudging();
            if (lastTailCutDidNotHelp()) {
                return undoLastTailCut();
            }
        }
        if (!tailIsNotOurs) {
            int window = Math.min(settledBlocks, history.size());
            if (slowTailIsPullingAway(history, window)) {
                rememberWhereTailBegan(threads);
                int cut = tailCutSize(threads);
                if (cut > 0) {
                    return cutForTail(history, window, threads, cut);
                }
            }
            if (ourTailStillLimitsGrowth(history, threads)) {
                return Step.HOLD;
            }
        }
        releaseTailLimitIfTailCleared(history);
        return Step.CARRY_ON;
    }

    int limitGrowth(LatencyHistory history, int growth, int threads) {
        if (allotmentLeftByTailCuts > 0 && tailIsStillActive(history)) {
            return Math.min(growth, allotmentLeftByTailCuts - threads);
        }
        return growth;
    }

    private void forgetTailIfGone(LatencyHistory history) {
        if (history.tailBlocks() == 0) {
            allotmentWhenTailBegan = -1;
            allotmentLeftByTailCuts = -1;
            tailIsNotOurs = false;
        }
    }

    private boolean judgingLastTailCut() {
        return blocksSinceTailCut > 0;
    }

    private void countTailWhileJudging(LatencyHistory history) {
        blocksSinceTailCut++;
        tailBlocksSinceTailCut += history.newestTailPulledAway() ? 1 : 0;
    }

    private boolean stillJudging() {
        return blocksSinceTailCut <= BLOCKS_TO_JUDGE_TAIL_CUT;
    }

    private void stopJudging() {
        blocksSinceTailCut = 0;
    }

    private boolean lastTailCutDidNotHelp() {
        double tailShareAfter = (double) tailBlocksSinceTailCut / BLOCKS_TO_JUDGE_TAIL_CUT;
        return tailShareAfter > TAIL_CUT_MUST_HALVE_TAIL * tailShareBeforeTailCut;
    }

    private Step undoLastTailCut() {
        tailIsNotOurs = true;
        allotmentLeftByTailCuts = -1;
        return Step.of(lastTailCut, "grow:tail-undo");
    }

    private static boolean slowTailIsPullingAway(LatencyHistory history, int window) {
        return history.tailBlocks(window) > TAIL_BLOCKS_BEFORE_CUT || tailInARow(history, window);
    }

    private static boolean tailInARow(LatencyHistory history, int window) {
        return window >= TAIL_BLOCKS_IN_A_ROW_BEFORE_CUT
                && history.tailBlocks(TAIL_BLOCKS_IN_A_ROW_BEFORE_CUT) == TAIL_BLOCKS_IN_A_ROW_BEFORE_CUT;
    }

    private void rememberWhereTailBegan(int threads) {
        if (allotmentWhenTailBegan < 0) {
            allotmentWhenTailBegan = threads;
        }
    }

    private int tailCutSize(int threads) {
        int cut = Math.max(1, (int) Math.ceil(threads * TAIL_CUT_SHARE));
        int lowestAllowed = (int) Math.ceil(allotmentWhenTailBegan * (1 - LARGEST_TOTAL_TAIL_CUT_SHARE));
        return Math.min(cut, threads - lowestAllowed);
    }

    private Step cutForTail(LatencyHistory history, int window, int threads, int cut) {
        int tailEvidence = Math.max(history.tailBlocks(window),
                tailInARow(history, window) ? TAIL_BLOCKS_IN_A_ROW_BEFORE_CUT : 0);
        allotmentLeftByTailCuts = threads - cut;
        blocksSinceTailCut = 1;
        tailBlocksSinceTailCut = 0;
        lastTailCut = cut;
        tailShareBeforeTailCut = (double) tailEvidence / Math.max(1, window);
        return Step.of(-cut, "cut:p99-tail");
    }

    private boolean ourTailStillLimitsGrowth(LatencyHistory history, int threads) {
        return tailIsStillActive(history) && allotmentLeftByTailCuts > 0 && threads >= allotmentLeftByTailCuts;
    }

    private static boolean tailIsStillActive(LatencyHistory history) {
        return history.tailBlocks() > TAIL_BLOCKS_BEFORE_CUT;
    }

    private void releaseTailLimitIfTailCleared(LatencyHistory history) {
        if (!tailIsStillActive(history)) {
            allotmentLeftByTailCuts = -1;
        }
    }
}
