package com.palmyralabs.taskmesh.simple.repository;

import com.palmyralabs.taskmesh.simple.entity.TmHistoryEventEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TmHistoryEventRepository extends JpaRepository<TmHistoryEventEntity, Long> {

    List<TmHistoryEventEntity> findByTaskTypeAndTaskIdOrderByIdAsc(String taskType, String taskId);
}
