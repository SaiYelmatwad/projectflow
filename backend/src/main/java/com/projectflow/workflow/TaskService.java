package com.projectflow.workflow;

import com.projectflow.access.AccessGuard;
import com.projectflow.access.Role;
import com.projectflow.common.ApiException;
import com.projectflow.realtime.WorkflowChanged;
import com.projectflow.workflow.Views.TaskView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskService {
    private final TaskRepository tasks;
    private final GraphStore graph;
    private final AccessGuard access;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    public TaskService(TaskRepository tasks, GraphStore graph, AccessGuard access, AuditLog audit,
                       JdbcClient jdbc, ApplicationEventPublisher events) {
        this.tasks = tasks;
        this.graph = graph;
        this.access = access;
        this.audit = audit;
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public TaskView create(UUID actor, UUID workflowId, String title, String description,
                           short priority, UUID assigneeId) {
        graph.lockShared(workflowId);
        if (!graph.status(workflowId).editable()) throw ApiException.conflict("Workflow is read only");
        UUID workspaceId = access.workspaceOf(workflowId);
        if (assigneeId != null && access.roleOf(workspaceId, assigneeId) == null) {
            throw ApiException.badRequest("Assignee is not a workspace member");
        }
        TaskNode task = tasks.saveAndFlush(new TaskNode(workflowId, title, description, priority, assigneeId));
        audit.record(workspaceId, workflowId, task.getId(), actor, "TASK_CREATED",
                null, TaskStatus.READY, Map.of());
        events.publishEvent(new WorkflowChanged(workflowId, "TASK_CREATED", List.of(task.getId())));
        return TaskView.of(task);
    }

    @Transactional
    public TaskView transition(UUID actor, UUID taskId, TaskStatus target, long expectedVersion) {
        UUID workflowId = jdbc.sql("SELECT workflow_id FROM task_nodes WHERE id = :id")
                .param("id", taskId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Not found"));
        graph.lockShared(workflowId);
        if (graph.status(workflowId) != WorkflowStatus.ACTIVE) {
            throw ApiException.conflict("Workflow is not active");
        }
        TaskNode task = tasks.findById(taskId).orElseThrow(() -> ApiException.notFound("Not found"));
        if (task.getVersion() != expectedVersion) throw ApiException.conflict("Stale task version");
        TaskStatus from = task.getStatus();
        if (!from.canMoveTo(target)) throw ApiException.conflict("Cannot move " + from + " to " + target);

        UUID workspaceId = access.workspaceOf(workflowId);
        if (task.getAssigneeId() != null && !task.getAssigneeId().equals(actor)
                && !access.roleOf(workspaceId, actor).atLeast(Role.ADMIN)) {
            throw ApiException.forbidden("Only the assignee or an admin can move this task");
        }
        task.moveTo(target);
        tasks.saveAndFlush(task);
        audit.record(workspaceId, workflowId, taskId, actor, "TASK_STATUS", from, target, Map.of());

        List<UUID> changed = new ArrayList<>(List.of(taskId));
        if (target == TaskStatus.COMPLETED) {
            for (UUID unblocked : graph.unblock(graph.successors(taskId))) {
                audit.record(workspaceId, workflowId, unblocked, actor, "TASK_UNBLOCKED",
                        TaskStatus.BLOCKED, TaskStatus.READY, Map.of("completedTaskId", taskId));
                changed.add(unblocked);
            }
        }
        events.publishEvent(new WorkflowChanged(workflowId, "TASK_STATUS", changed));
        return TaskView.of(task);
    }
}
