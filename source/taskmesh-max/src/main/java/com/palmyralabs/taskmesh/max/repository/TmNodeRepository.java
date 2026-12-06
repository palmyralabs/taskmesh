package com.palmyralabs.taskmesh.max.repository;

import java.time.Instant;

import com.palmyralabs.taskmesh.max.entity.TmNodeEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TmNodeRepository extends JpaRepository<TmNodeEntity, String> {

    /** Nodes heard from after {@code since} and not paused: the cluster's live nodes (2026-12-06). */
    @Transactional(readOnly = true)
    @Query("select count(n) from TmNodeEntity n where n.lastHeartbeatAt > :since and n.paused = false")
    long countLive(@Param("since") Instant since);
}
