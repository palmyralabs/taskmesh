package com.palmyralabs.taskmesh.max.jpa.entity;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class PartitionedTaskId implements Serializable {
    private String taskType;
    private String taskId;
    private String partitionKey;
}
