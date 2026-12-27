package com.projectflow.workflow;

import com.projectflow.idempotency.IdempotencyService;
import com.projectflow.workflow.Views.TaskView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class TaskController {
    record NewTask(@NotBlank @Size(max = 200) String title, @Size(max = 5000) String description,
                   @Min(0) @Max(100) int priority, UUID assigneeId) {}
    record Transition(@NotNull TaskStatus target, @NotNull Long version) {}

    private final TaskService tasks;
    private final IdempotencyService idempotency;

    public TaskController(TaskService tasks, IdempotencyService idempotency) {
        this.tasks = tasks;
        this.idempotency = idempotency;
    }

    @PostMapping("/workflows/{workflowId}/tasks")
    @PreAuthorize("@access.workflow(#workflowId, 'MEMBER')")
    ResponseEntity<TaskView> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workflowId,
                                    @RequestHeader("Idempotency-Key") String key,
                                    @Valid @RequestBody NewTask body) {
        UUID actor = UUID.fromString(jwt.getSubject());
        return respond(idempotency.execute(actor, key, "create-task:" + workflowId, body, TaskView.class, 201,
                () -> tasks.create(actor, workflowId, body.title(), body.description(),
                        (short) body.priority(), body.assigneeId())));
    }

    @PostMapping("/tasks/{taskId}/transitions")
    @PreAuthorize("@access.task(#taskId, 'MEMBER')")
    ResponseEntity<TaskView> transition(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID taskId,
                                        @RequestHeader("Idempotency-Key") String key,
                                        @Valid @RequestBody Transition body) {
        UUID actor = UUID.fromString(jwt.getSubject());
        return respond(idempotency.execute(actor, key, "transition-task:" + taskId, body, TaskView.class, 200,
                () -> tasks.transition(actor, taskId, body.target(), body.version())));
    }

    private static ResponseEntity<TaskView> respond(IdempotencyService.Result<TaskView> result) {
        return ResponseEntity.status(result.status())
                .header("Idempotency-Replayed", String.valueOf(result.replayed()))
                .body(result.body());
    }
}
