/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmControlFlagEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmNodeEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmControlFlagRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmNodeRepository;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.PauseController;
import com.palmyralabs.taskmesh.api.RateLimitedLog;
import com.palmyralabs.taskmesh.api.TaskmeshLoggers;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j(topic = TaskmeshLoggers.ENGINE)
public class JpaPauseController implements PauseController {

    private final RateLimitedLog refreshFailures = new RateLimitedLog(log);

    private final TmControlFlagRepository controlFlagRepository;
    private final TmNodeRepository nodeRepository;
    private final NodeInfoProvider nodeInfoProvider;
    private final Duration pollInterval;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "taskmesh-jpa-control-flag-poller");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean started = new AtomicBoolean(false);

    private volatile boolean clusterPauseRequested;
    private volatile boolean nodePauseRequested;

    public JpaPauseController(TmControlFlagRepository controlFlagRepository, TmNodeRepository nodeRepository,
            NodeInfoProvider nodeInfoProvider, Duration pollInterval) {
        this.controlFlagRepository = controlFlagRepository;
        this.nodeRepository = nodeRepository;
        this.nodeInfoProvider = nodeInfoProvider;
        this.pollInterval = pollInterval;
    }

    @Override
    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        refresh();
        long millis = pollInterval.toMillis();
        scheduler.scheduleWithFixedDelay(this::refreshKeepingLastStateOnFailure, millis, millis,
                TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        scheduler.shutdownNow();
    }

    private TmControlFlagEntity currentControlFlagRow() {
        return controlFlagRepository.findById(1).orElseGet(() -> {
            TmControlFlagEntity entity = new TmControlFlagEntity();
            entity.setId(1);
            entity.setPauseRequested(false);
            return controlFlagRepository.save(entity);
        });
    }

    private void refreshKeepingLastStateOnFailure() {
        try {
            refresh();
        } catch (RuntimeException e) {
            refreshFailures.warn("pause flags could not be read on node {}; keeping the last known state",
                    nodeInfoProvider.nodeId(), e);
        }
    }

    private void refresh() {
        boolean cluster = currentControlFlagRow().isPauseRequested();
        boolean node = nodeRepository != null
                && nodeRepository.findById(nodeInfoProvider.nodeId()).map(TmNodeEntity::isPaused).orElse(false);
        if (cluster != clusterPauseRequested) {
            log.info("cluster {} seen on node {}", cluster ? "pause" : "resume", nodeInfoProvider.nodeId());
        }
        if (node != nodePauseRequested) {
            log.info("node {} {}", nodeInfoProvider.nodeId(), node ? "paused" : "resumed");
        }
        clusterPauseRequested = cluster;
        nodePauseRequested = node;
    }

    @Override
    public boolean isPauseRequested() {
        return clusterPauseRequested || nodePauseRequested;
    }

    @Override
    public void requestPause() {
        TmControlFlagEntity row = currentControlFlagRow();
        row.setPauseRequested(true);
        controlFlagRepository.save(row);
        clusterPauseRequested = true;
        log.info("cluster pause requested on node {}", nodeInfoProvider.nodeId());
    }

    @Override
    public void resume() {
        TmControlFlagEntity row = currentControlFlagRow();
        row.setPauseRequested(false);
        controlFlagRepository.save(row);
        clusterPauseRequested = false;
        log.info("cluster resume requested on node {}", nodeInfoProvider.nodeId());
    }
}
