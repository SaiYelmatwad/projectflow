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
@Table(name = "workflows")
public class Workflow {
    @Id
    private UUID id;
    @Column(name = "workspace_id", updatable = false)
    private UUID workspaceId;
    private String name;
    @Enumerated(EnumType.STRING)
    private WorkflowStatus status;
    @Version
    private Long version;
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Workflow() {}

    public Workflow(UUID workspaceId, String name, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.workspaceId = workspaceId;
        this.name = name;
        this.createdBy = createdBy;
        this.status = WorkflowStatus.DRAFT;
        this.createdAt = this.updatedAt = Instant.now();
    }

    public void moveTo(WorkflowStatus next) {
        this.status = next;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getWorkspaceId() { return workspaceId; }
    public String getName() { return name; }
    public WorkflowStatus getStatus() { return status; }
    public Long getVersion() { return version; }
}
