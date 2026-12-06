package com.palmyralabs.taskmesh.max;

import java.time.Duration;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;

import com.palmyralabs.taskmesh.api.NodeInfoProvider;
import com.palmyralabs.taskmesh.max.entity.TmNodeEntity;
import com.palmyralabs.taskmesh.max.repository.TmNodeRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Upserts this node's row in {@code tm_node} on a fixed interval — the
 * cluster's own record of which nodes exist and when each was last heard
 * from, independent of whether the node is actively claiming or executing
 * any task at that moment. Distinct from {@link
 * com.palmyralabs.taskmesh.api.HeartbeatStrategy}, which renews the lease on
 * one in-flight task; this is node presence, not task ownership.
 *
 * <p>2026-12-06: every {@code taskmesh.node-heartbeat-interval-minutes} (default 1, was 15), first at startup; after
 * each upsert it counts the cluster's live nodes (heard from within {@link #LIVE_WINDOW}, not paused) for the pressure
 * engine's usage-mode detector. A node joining counts at once; one gone stops counting once its row is that old.
 *
 * <p>{@code find-then-save} rather than a native upsert: one row per node per minute is far too little for the
 * write-contention concerns that justify a native {@code ON CONFLICT} elsewhere in this codebase (e.g. {@code
 * PartitionedTaskLedger.enqueue}). Spring Data's generated {@code save()} is already transactional per call.
 */
@Slf4j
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
            log.info("live nodes {} -> {}", liveNodes, live);
        }
        liveNodes = live;
    }

    /** The cluster's live nodes at the last heartbeat, at least 1 (this node). */
    public int liveNodes() {
        return liveNodes;
    }
}
