package com.palmyralabs.taskmesh.pro.repository;

import com.palmyralabs.taskmesh.pro.entity.TmHistoryEventEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TmHistoryEventRepository extends JpaRepository<TmHistoryEventEntity, Long> {

    List<TmHistoryEventEntity> findByTaskTypeAndTaskIdOrderByIdAsc(String taskType, String taskId);
}
