/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

class PartitionDrainRatesTest {

    private static final long SECOND = 1_000_000_000L;
    private static final String P1 = PartitionDrainRates.key("T", "P1");

    @Test
    void unknownUntilWarmedUpThenSmoothed() {
        PartitionDrainRates r = new PartitionDrainRates();
        r.tick(0, Set.of(P1));
        assertTrue(r.rate(P1).isEmpty(), "no history");
        for (int i = 0; i < 10; i++) {
            r.recordClaim("T", "P1");
        }
        r.tick(SECOND, Set.of(P1));
        assertTrue(r.rate(P1).isEmpty(), "one tick is not enough");
        for (int i = 0; i < 10; i++) {
            r.recordClaim("T", "P1");
        }
        r.tick(2 * SECOND, Set.of(P1));
        assertEquals(10.0, r.rate(P1).getAsDouble(), 1e-9, "10 claims a second");
        r.tick(3 * SECOND, Set.of(P1));
        assertEquals(7.0, r.rate(P1).getAsDouble(), 1e-9, "EWMA 0.3 towards 0");
    }

    @Test
    void forgottenWhenNothingInFlightAndNothingClaimed() {
        PartitionDrainRates r = new PartitionDrainRates();
        r.tick(0, Set.of(P1));
        r.recordClaim("T", "P1");
        r.tick(SECOND, Set.of(P1));
        r.tick(2 * SECOND, Set.of(P1));
        assertTrue(r.rate(P1).isPresent());
        r.tick(3 * SECOND, Set.of());
        assertTrue(r.rate(P1).isEmpty(), "drained and idle: forgotten, unknown again");
    }
}
