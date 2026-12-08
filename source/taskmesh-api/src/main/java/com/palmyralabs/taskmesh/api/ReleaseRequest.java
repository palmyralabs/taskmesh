package com.palmyralabs.taskmesh.api;

import java.time.Instant;

public record ReleaseRequest(TerminalDisposition disposition, String reasonCode, String errorSummary,
        Instant notBefore) {

    public ReleaseRequest(TerminalDisposition disposition, String reasonCode, String errorSummary) {
        this(disposition, reasonCode, errorSummary, null);
    }

    public static ReleaseRequest completed() {
        return new ReleaseRequest(TerminalDisposition.COMPLETED, null, null);
    }

    public static ReleaseRequest retry(String reasonCode, String errorSummary) {
        return new ReleaseRequest(TerminalDisposition.RETRY, reasonCode, errorSummary);
    }

    public static ReleaseRequest yielded(String reasonCode, String errorSummary) {
        return new ReleaseRequest(TerminalDisposition.YIELD, reasonCode, errorSummary);
    }

    public static ReleaseRequest heldUntil(String reasonCode, Instant notBefore) {
        return new ReleaseRequest(TerminalDisposition.YIELD, reasonCode, null, notBefore);
    }

    public static ReleaseRequest failedTerminal(String reasonCode, String errorSummary) {
        return new ReleaseRequest(TerminalDisposition.FAILED_TERMINAL, reasonCode, errorSummary);
    }
}
