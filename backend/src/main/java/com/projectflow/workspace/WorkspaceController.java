package com.projectflow.workspace;

import com.projectflow.access.Role;
import com.projectflow.workflow.AuditLog;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces")
public class WorkspaceController {
    record Create(@NotBlank @Size(max = 100) String name) {}
    record Member(@NotBlank @Email String email, @NotNull Role role) {}

    private final WorkspaceService workspaces;
    private final AuditLog audit;

    public WorkspaceController(WorkspaceService workspaces, AuditLog audit) {
        this.workspaces = workspaces;
        this.audit = audit;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    WorkspaceService.Workspace create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Create body) {
        return workspaces.create(UUID.fromString(jwt.getSubject()), body.name());
    }

    @GetMapping
    List<WorkspaceService.Workspace> list(@AuthenticationPrincipal Jwt jwt) {
        return workspaces.list(UUID.fromString(jwt.getSubject()));
    }

    @PutMapping("/{workspaceId}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@access.workspace(#workspaceId, 'ADMIN')")
    void setMember(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId, @Valid @RequestBody Member body) {
        workspaces.setMember(UUID.fromString(jwt.getSubject()), workspaceId, body.email(), body.role());
    }

    @DeleteMapping("/{workspaceId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@access.workspace(#workspaceId, 'ADMIN')")
    void removeMember(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID workspaceId, @PathVariable UUID userId) {
        workspaces.removeMember(UUID.fromString(jwt.getSubject()), workspaceId, userId);
    }

    @GetMapping("/{workspaceId}/audit")
    @PreAuthorize("@access.workspace(#workspaceId, 'ADMIN')")
    List<AuditLog.Entry> audit(@PathVariable UUID workspaceId) {
        return audit.forWorkspace(workspaceId);
    }
}
