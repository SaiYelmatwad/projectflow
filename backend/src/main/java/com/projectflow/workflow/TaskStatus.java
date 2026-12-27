package com.projectflow.workflow;

/** User-driven transitions only. BLOCKED <-> READY is managed by the engine. */
public enum TaskStatus {
    BLOCKED, READY, IN_PROGRESS, COMPLETED, FAILED, CANCELLED;

    public boolean canMoveTo(TaskStatus next) {
        return switch (this) {
            case BLOCKED -> next == CANCELLED;
            case READY -> next == IN_PROGRESS || next == CANCELLED;
            case IN_PROGRESS -> next == COMPLETED || next == FAILED || next == READY;
            case FAILED -> next == READY || next == CANCELLED;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
