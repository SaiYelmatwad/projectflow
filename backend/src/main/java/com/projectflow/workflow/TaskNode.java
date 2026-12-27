package com.projectflow.workflow;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "task_nodes")
public class TaskNode {
    @Id
    private UUID id;
    @Column(name = "workflow_id", updatable = false)
    private UUID workflowId;
    private String title;
    private String description;
    @Enumerated(EnumType.STRING)
    private TaskStatus status;
    private short priority;
    @Column(name = "assignee_id")
    private UUID assigneeId;
    @Version
    private Long version;
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected TaskNode() {}

    public TaskNode(UUID workflowId, String title, String description, short priority, UUID assigneeId) {
        this.id = UUID.randomUUID();
        this.workflowId = workflowId;
        this.title = title;
        this.description = description;
        this.priority = priority;
        this.assigneeId = assigneeId;
        this.status = TaskStatus.READY;
        this.createdAt = this.updatedAt = Instant.now();
    }

    public void moveTo(TaskStatus next) {
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getWorkflowId() { return workflowId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public TaskStatus getStatus() { return status; }
    public short getPriority() { return priority; }
    public UUID getAssigneeId() { return assigneeId; }
    public Long getVersion() { return version; }
}
