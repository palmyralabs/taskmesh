/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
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
