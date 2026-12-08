package com.palmyralabs.taskmesh.engine.impl;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;

import java.net.InetAddress;
import java.net.UnknownHostException;

public class DefaultNodeInfoProvider implements NodeInfoProvider {

    private final String nodeId;

    public DefaultNodeInfoProvider() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "unknown-host";
        }
        this.nodeId = host + "-" + ProcessHandle.current().pid();
    }

    @Override
    public String nodeId() {
        return nodeId;
    }
}
