package com.projectflow.workflow;

import com.projectflow.common.ApiException;
import com.projectflow.realtime.GraphCache;
import com.projectflow.realtime.WorkflowChanged;
import com.projectflow.workflow.Views.Graph;
import com.projectflow.workflow.Views.TaskView;
import com.projectflow.workflow.Views.WorkflowView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;

@Service
public class WorkflowService {
    private final WorkflowRepository workflows;
    private final TaskRepository tasks;
    private final GraphStore graph;
    private final GraphCache cache;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate snapshot;

    public WorkflowService(WorkflowRepository workflows, TaskRepository tasks, GraphStore graph, GraphCache cache,
                           AuditLog audit, ApplicationEventPublisher events, PlatformTransactionManager manager) {
        this.workflows = workflows;
        this.tasks = tasks;
        this.graph = graph;
        this.cache = cache;
        this.audit = audit;
        this.events = events;
        this.snapshot = new TransactionTemplate(manager);
        this.snapshot.setReadOnly(true);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    @Transactional
    public WorkflowView create(UUID actor, UUID workspaceId, String name) {
        Workflow workflow = workflows.saveAndFlush(new Workflow(workspaceId, name, actor));
        audit.record(workspaceId, workflow.getId(), null, actor, "WORKFLOW_CREATED",
                null, WorkflowStatus.DRAFT, Map.of());
        return WorkflowView.of(workflow);
    }

    public List<WorkflowView> list(UUID workspaceId) {
        return workflows.findByWorkspaceIdOrderByUpdatedAtDesc(workspaceId).stream().map(WorkflowView::of).toList();
    }

    @Transactional
    public WorkflowView changeStatus(UUID actor, UUID workflowId, WorkflowStatus target, long expectedVersion) {
        graph.lockExclusive(workflowId);
        Workflow workflow = workflows.findById(workflowId).orElseThrow(() -> ApiException.notFound("Not found"));
        if (workflow.getVersion() != expectedVersion) throw ApiException.conflict("Stale workflow version");
        WorkflowStatus from = workflow.getStatus();
        if (!from.canMoveTo(target)) throw ApiException.conflict("Cannot move " + from + " to " + target);
        if (target == WorkflowStatus.COMPLETED && graph.hasOpenTasks(workflowId)) {
            throw ApiException.conflict("Workflow still has open tasks");
        }
        workflow.moveTo(target);
        workflows.saveAndFlush(workflow);
        audit.record(workflow.getWorkspaceId(), workflowId, null, actor, "WORKFLOW_STATUS", from, target, Map.of());
        events.publishEvent(new WorkflowChanged(workflowId, "WORKFLOW_STATUS", List.of()));
        return WorkflowView.of(workflow);
    }

    @Transactional
    public void addEdge(UUID actor, UUID workflowId, UUID predecessor, UUID successor) {
        graph.lockExclusive(workflowId);
        requireEditable(workflowId);
        if (predecessor.equals(successor)) throw ApiException.conflict("A task cannot depend on itself");
        TaskStatus successorStatus = graph.lockTask(workflowId, successor);
        TaskStatus predecessorStatus = graph.lockTask(workflowId, predecessor);
        if (successorStatus != TaskStatus.READY && successorStatus != TaskStatus.BLOCKED) {
            throw ApiException.conflict("Cannot add a dependency to a " + successorStatus + " task");
        }
        if (graph.reaches(successor, predecessor)) throw ApiException.conflict("Dependency would create a cycle");
        graph.insertEdge(workflowId, predecessor, successor);
        if (predecessorStatus != TaskStatus.COMPLETED) graph.block(successor);
        changed(actor, workflowId, "EDGE_ADDED", predecessor, successor);
    }

    @Transactional
    public void removeEdge(UUID actor, UUID workflowId, UUID predecessor, UUID successor) {
        graph.lockExclusive(workflowId);
        requireEditable(workflowId);
        if (!graph.deleteEdge(workflowId, predecessor, successor)) {
            throw ApiException.notFound("Dependency not found");
        }
        graph.unblock(List.of(successor));
        changed(actor, workflowId, "EDGE_REMOVED", predecessor, successor);
    }

    public Graph graph(UUID workflowId) {
        return cache.get(workflowId).orElseGet(() -> {
            Graph loaded = snapshot.execute(state -> new Graph(
                    workflows.findById(workflowId).map(WorkflowView::of)
                            .orElseThrow(() -> ApiException.notFound("Not found")),
                    tasks.findByWorkflowIdOrderByCreatedAt(workflowId).stream().map(TaskView::of).toList(),
                    graph.edges(workflowId)));
            cache.put(loaded);
            return loaded;
        });
    }

    /** Unblocked tasks, highest priority first. Read from the database, never the cache. */
    public List<TaskView> ready(UUID workflowId) {
        return tasks.findByWorkflowIdAndStatusOrderByPriorityDescCreatedAtAsc(workflowId, TaskStatus.READY)
                .stream().map(TaskView::of).toList();
    }

    private void requireEditable(UUID workflowId) {
        if (!graph.status(workflowId).editable()) throw ApiException.conflict("Workflow is read only");
    }

    private void changed(UUID actor, UUID workflowId, String action, UUID predecessor, UUID successor) {
        UUID workspaceId = workflows.findById(workflowId).orElseThrow().getWorkspaceId();
        audit.record(workspaceId, workflowId, successor, actor, action, null, null,
                Map.of("predecessorId", predecessor, "successorId", successor));
        events.publishEvent(new WorkflowChanged(workflowId, action, List.of(predecessor, successor)));
    }
}
