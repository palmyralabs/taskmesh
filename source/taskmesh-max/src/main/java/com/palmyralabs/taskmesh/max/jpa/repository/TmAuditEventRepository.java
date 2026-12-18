package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.TmAuditEventEntity;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TmAuditEventRepository extends JpaRepository<TmAuditEventEntity, Long> {
}
