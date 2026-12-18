/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.premium;

final class BlocksInARow {

    private final int needed;
    private int count;

    BlocksInARow(int needed) {
        this.needed = needed;
    }

    void count(boolean matched) {
        count = matched ? count + 1 : 0;
    }

    boolean reached() {
        return count >= needed;
    }

    void reset() {
        count = 0;
    }
}
