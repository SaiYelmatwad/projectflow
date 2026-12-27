package com.projectflow.workflow;

import com.projectflow.realtime.SseHub;
import com.projectflow.workflow.Views.Edge;
import com.projectflow.workflow.Views.Graph;
import com.projectflow.workflow.Views.TaskView;
import com.projectflow.workflow.Views.WorkflowView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class WorkflowController {
    record Create(@NotBlank @Size(max = 200) String name) {}
    record StatusChange(@NotNull WorkflowStatus target, @NotNull Long version) {}
    record NewEdge(@NotNull UUID predecessorId, @NotNull UUID successorId) {}

    private final WorkflowService workflows;
    private final AuditLog audit;
    private final SseHub hub;

    public WorkflowController(WorkflowService workflows, AuditLog audit, SseHub hub) {
        this.workflows = workflows;
        this.audit = audit;
        this.hub = hub;
    }

    @PostMapping("/workspaces/{workspaceId}/workflows")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@access.workspace(#workspaceId, 'MEMBER')")
    WorkflowView create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId,
                        @Valid @RequestBody Create body) {
        return workflows.create(UUID.fromString(jwt.getSubject()), workspaceId, body.name());
    }

    @GetMapping("/workspaces/{workspaceId}/workflows")
    @PreAuthorize("@access.workspace(#workspaceId, 'VIEWER')")
    List<WorkflowView> list(@PathVariable UUID workspaceId) {
        return workflows.list(workspaceId);
    }

    @GetMapping("/workflows/{workflowId}")
    @PreAuthorize("@access.workflow(#workflowId, 'VIEWER')")
    Graph graph(@PathVariable UUID workflowId) {
        return workflows.graph(workflowId);
    }

    @GetMapping("/workflows/{workflowId}/ready")
    @PreAuthorize("@access.workflow(#workflowId, 'VIEWER')")
    List<TaskView> ready(@PathVariable UUID workflowId) {
        return workflows.ready(workflowId);
    }

    @PostMapping("/workflows/{workflowId}/status")
    @PreAuthorize("@access.workflow(#workflowId, 'ADMIN')")
    WorkflowView status(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workflowId,
                        @Valid @RequestBody StatusChange body) {
        return workflows.changeStatus(UUID.fromString(jwt.getSubject()), workflowId, body.target(), body.version());
    }

    @PostMapping("/workflows/{workflowId}/edges")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@access.workflow(#workflowId, 'MEMBER')")
    Edge addEdge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workflowId, @Valid @RequestBody NewEdge body) {
        workflows.addEdge(UUID.fromString(jwt.getSubject()), workflowId, body.predecessorId(), body.successorId());
        return new Edge(body.predecessorId(), body.successorId());
    }

    @DeleteMapping("/workflows/{workflowId}/edges")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@access.workflow(#workflowId, 'MEMBER')")
    void removeEdge(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workflowId,
                    @RequestParam UUID predecessorId, @RequestParam UUID successorId) {
        workflows.removeEdge(UUID.fromString(jwt.getSubject()), workflowId, predecessorId, successorId);
    }

    @GetMapping("/workflows/{workflowId}/history")
    @PreAuthorize("@access.workflow(#workflowId, 'VIEWER')")
    List<AuditLog.Entry> history(@PathVariable UUID workflowId) {
        return audit.forWorkflow(workflowId);
    }

    @GetMapping(path = "/workflows/{workflowId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("@access.workflow(#workflowId, 'VIEWER')")
    SseEmitter events(@PathVariable UUID workflowId) {
        return hub.subscribe(workflowId);
    }
}
