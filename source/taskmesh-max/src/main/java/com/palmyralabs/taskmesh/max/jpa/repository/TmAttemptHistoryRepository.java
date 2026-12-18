package com.palmyralabs.taskmesh.max.jpa.repository;

import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryEntity;
import com.palmyralabs.taskmesh.max.jpa.entity.TmAttemptHistoryId;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TmAttemptHistoryRepository extends JpaRepository<TmAttemptHistoryEntity, TmAttemptHistoryId> {
}
