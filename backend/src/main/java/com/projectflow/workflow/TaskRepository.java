package com.projectflow.workflow;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskRepository extends JpaRepository<TaskNode, UUID> {
    List<TaskNode> findByWorkflowIdOrderByCreatedAt(UUID workflowId);
    List<TaskNode> findByWorkflowIdAndStatusOrderByPriorityDescCreatedAtAsc(UUID workflowId, TaskStatus status);
}
