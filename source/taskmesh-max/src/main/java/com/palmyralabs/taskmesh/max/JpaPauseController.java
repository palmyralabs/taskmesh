package com.palmyralabs.taskmesh.max;

import com.palmyralabs.taskmesh.max.jpa.entity.TmControlFlagEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmNodeEntity;
import com.palmyralabs.taskmesh.max.jpa.repository.TmControlFlagRepository;
import com.palmyralabs.taskmesh.max.jpa.repository.TmNodeRepository;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.api.PauseController;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class JpaPauseController implements PauseController {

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
        scheduler.scheduleWithFixedDelay(this::refresh, millis, millis, TimeUnit.MILLISECONDS);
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

    private void refresh() {
        clusterPauseRequested = currentControlFlagRow().isPauseRequested();
        nodePauseRequested = nodeRepository != null
                && nodeRepository.findById(nodeInfoProvider.nodeId()).map(TmNodeEntity::isPaused).orElse(false);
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
    }

    @Override
    public void resume() {
        TmControlFlagEntity row = currentControlFlagRow();
        row.setPauseRequested(false);
        controlFlagRepository.save(row);
        clusterPauseRequested = false;
    }
}
