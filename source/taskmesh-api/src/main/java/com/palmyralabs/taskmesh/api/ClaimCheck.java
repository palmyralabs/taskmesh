package com.palmyralabs.taskmesh.api;

import java.time.Instant;

public interface ClaimCheck {

    ClaimCheck NONE = new ClaimCheck() {
        @Override
        public ClaimVerdict check(TaskContext ctx) {
            return ClaimVerdict.CONTINUE;
        }

        @Override
        public Instant nextRetryAt(TaskContext ctx) {
            return null;
        }
    };

    ClaimVerdict check(TaskContext ctx);

    Instant nextRetryAt(TaskContext ctx);
}
