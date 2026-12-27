package com.projectflow.access;

import com.projectflow.common.ApiException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Used from @PreAuthorize. Non-members get 404 so that ids cannot be probed. */
@Component("access")
public class AccessGuard {
    private final JdbcClient jdbc;

    public AccessGuard(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean workspace(UUID workspaceId, Role required) {
        UUID user = UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName());
        Role actual = roleOf(workspaceId, user);
        if (actual == null) throw ApiException.notFound("Not found");
        return actual.atLeast(required);
    }

    public boolean workflow(UUID workflowId, Role required) {
        return workspace(workspaceOf(workflowId), required);
    }

    public boolean task(UUID taskId, Role required) {
        UUID workflowId = jdbc.sql("SELECT workflow_id FROM task_nodes WHERE id = :id")
                .param("id", taskId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Not found"));
        return workflow(workflowId, required);
    }

    public UUID workspaceOf(UUID workflowId) {
        return jdbc.sql("SELECT workspace_id FROM workflows WHERE id = :id")
                .param("id", workflowId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Not found"));
    }

    /** Returns null when the user is not a member. */
    public Role roleOf(UUID workspaceId, UUID userId) {
        return jdbc.sql("SELECT role_name FROM memberships WHERE workspace_id = :ws AND user_id = :user")
                .param("ws", workspaceId).param("user", userId)
                .query(String.class).optional().map(Role::valueOf).orElse(null);
    }
}
