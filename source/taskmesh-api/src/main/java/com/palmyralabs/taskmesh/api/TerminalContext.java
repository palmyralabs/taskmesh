package com.palmyralabs.taskmesh.api;

import java.time.Instant;

public interface TerminalContext extends TaskInfo {

    TerminalOutcome outcome();

    String reasonCode();

    String errorSummary();

    String nodeId();

    Instant terminalAt();
}
