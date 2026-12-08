package com.palmyralabs.taskmesh.api;

public interface AuditEventSink {

    void record(AuditEvent event);
}
