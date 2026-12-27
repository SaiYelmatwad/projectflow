package com.projectflow.workflow;

public enum WorkflowStatus {
    DRAFT, ACTIVE, COMPLETED, ARCHIVED;

    public boolean canMoveTo(WorkflowStatus next) {
        return switch (this) {
            case DRAFT -> next == ACTIVE || next == ARCHIVED;
            case ACTIVE -> next == COMPLETED || next == ARCHIVED;
            case COMPLETED -> next == ARCHIVED;
            case ARCHIVED -> false;
        };
    }

    public boolean editable() {
        return this == DRAFT || this == ACTIVE;
    }
}
