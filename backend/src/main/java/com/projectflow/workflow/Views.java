package com.projectflow.workflow;

import java.util.List;
import java.util.UUID;

/** API representations, kept separate from the JPA entities. */
public final class Views {
    private Views() {}

    public record WorkflowView(UUID id, UUID workspaceId, String name, WorkflowStatus status, long version) {
        static WorkflowView of(Workflow w) {
            return new WorkflowView(w.getId(), w.getWorkspaceId(), w.getName(), w.getStatus(), w.getVersion());
        }
    }

    public record TaskView(UUID id, UUID workflowId, String title, String description, TaskStatus status,
                           int priority, UUID assigneeId, long version) {
        static TaskView of(TaskNode t) {
            return new TaskView(t.getId(), t.getWorkflowId(), t.getTitle(), t.getDescription(), t.getStatus(),
                    t.getPriority(), t.getAssigneeId(), t.getVersion());
        }
    }

    public record Edge(UUID predecessorId, UUID successorId) {}

    public record Graph(WorkflowView workflow, List<TaskView> tasks, List<Edge> edges) {}
}
