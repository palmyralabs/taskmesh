/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.pro;

import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.pro.entity.TmNodeEntity;
import com.palmyralabs.taskmesh.pro.repository.TmNodeRepository;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class NodeHeartbeatWriter {

    private final TmNodeRepository repository;
    private final NodeInfoProvider nodeInfoProvider;

    @Scheduled(fixedDelayString = "#{${taskmesh.node-heartbeat-interval-minutes:15} * 60000}")
    public void heartbeat() {
        Instant now = Instant.now();
        String nodeId = nodeInfoProvider.nodeId();

        TmNodeEntity node = repository.findById(nodeId).orElseGet(() -> {
            TmNodeEntity created = new TmNodeEntity();
            created.setNodeId(nodeId);
            created.setFirstSeenAt(now);
            return created;
        });
        node.setLastHeartbeatAt(now);
        repository.save(node);
    }
}
