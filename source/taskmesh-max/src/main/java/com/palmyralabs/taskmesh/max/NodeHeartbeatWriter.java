/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import java.time.Duration;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;
import com.palmyralabs.taskmesh.max.jpa.entity.TmNodeEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmNodeRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j(topic = TaskmeshLoggers.CLUSTER)
@RequiredArgsConstructor
public class NodeHeartbeatWriter {

    static final Duration LIVE_WINDOW = Duration.ofMinutes(5);

    private final TmNodeRepository repository;
    private final NodeInfoProvider nodeInfoProvider;
    private volatile int liveNodes = 1;

    @Scheduled(fixedDelayString = "#{${taskmesh.node-heartbeat-interval-minutes:1} * 60000}")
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
        int live = (int) Math.max(1, repository.countLive(now.minus(LIVE_WINDOW)));
        if (live != liveNodes) {
            log.info("live nodes {} -> {}, seen from node {}", liveNodes, live, nodeId);
        }
        liveNodes = live;
    }

    public int liveNodes() {
        return liveNodes;
    }
}
