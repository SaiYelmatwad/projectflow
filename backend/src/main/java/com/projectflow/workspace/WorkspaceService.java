package com.projectflow.workspace;

import com.projectflow.access.AccessGuard;
import com.projectflow.access.Role;
import com.projectflow.common.ApiException;
import com.projectflow.workflow.AuditLog;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceService {
    public record Workspace(UUID id, String name, Role role) {}

    private final JdbcClient jdbc;
    private final AccessGuard access;
    private final AuditLog audit;

    public WorkspaceService(JdbcClient jdbc, AccessGuard access, AuditLog audit) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
    }

    @Transactional
    public Workspace create(UUID actor, String name) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO workspaces (id, name) VALUES (:id, :name)")
                .param("id", id).param("name", name).update();
        upsert(id, actor, Role.OWNER);
        audit.record(id, null, null, actor, "WORKSPACE_CREATED", null, null, Map.of());
        return new Workspace(id, name, Role.OWNER);
    }

    public List<Workspace> list(UUID actor) {
        return jdbc.sql("""
                        SELECT w.id, w.name, m.role_name FROM workspaces w
                        JOIN memberships m ON m.workspace_id = w.id
                        WHERE m.user_id = :user ORDER BY w.name""")
                .param("user", actor)
                .query((rs, n) -> new Workspace(rs.getObject("id", UUID.class), rs.getString("name"),
                        Role.valueOf(rs.getString("role_name"))))
                .list();
    }

    @Transactional
    public void setMember(UUID actor, UUID workspaceId, String email, Role role) {
        List<UUID> owners = lockOwners(workspaceId);
        UUID target = jdbc.sql("SELECT id FROM users WHERE lower(email) = lower(:email)")
                .param("email", email.trim()).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("User not found"));
        guardOwnerChange(actor, workspaceId, target, role, owners);
        upsert(workspaceId, target, role);
        audit.record(workspaceId, null, null, actor, "MEMBER_SET", null, null,
                Map.of("userId", target, "role", role));
    }

    @Transactional
    public void removeMember(UUID actor, UUID workspaceId, UUID target) {
        guardOwnerChange(actor, workspaceId, target, null, lockOwners(workspaceId));
        jdbc.sql("DELETE FROM memberships WHERE workspace_id = :ws AND user_id = :user")
                .param("ws", workspaceId).param("user", target).update();
        jdbc.sql("""
                UPDATE task_nodes SET assignee_id = NULL, version = version + 1, updated_at = now()
                WHERE assignee_id = :user
                  AND workflow_id IN (SELECT id FROM workflows WHERE workspace_id = :ws)""")
                .param("ws", workspaceId).param("user", target).update();
        audit.record(workspaceId, null, null, actor, "MEMBER_REMOVED", null, null, Map.of("userId", target));
    }

    /** Serializes membership changes so two requests cannot remove the last two owners. */
    private List<UUID> lockOwners(UUID workspaceId) {
        jdbc.sql("SELECT id FROM workspaces WHERE id = :ws FOR NO KEY UPDATE")
                .param("ws", workspaceId).query(UUID.class).single();
        return jdbc.sql("SELECT user_id FROM memberships WHERE workspace_id = :ws AND role_name = 'OWNER'")
                .param("ws", workspaceId).query(UUID.class).list();
    }

    private void guardOwnerChange(UUID actor, UUID workspaceId, UUID target, Role newRole, List<UUID> owners) {
        boolean touchesOwner = owners.contains(target) || newRole == Role.OWNER;
        if (touchesOwner && access.roleOf(workspaceId, actor) != Role.OWNER) {
            throw ApiException.forbidden("Only an owner can change ownership");
        }
        if (owners.contains(target) && newRole != Role.OWNER && owners.size() == 1) {
            throw ApiException.conflict("A workspace needs at least one owner");
        }
    }

    private void upsert(UUID workspaceId, UUID userId, Role role) {
        jdbc.sql("""
                        INSERT INTO memberships (workspace_id, user_id, role_name) VALUES (:ws, :user, :role)
                        ON CONFLICT (workspace_id, user_id) DO UPDATE SET role_name = EXCLUDED.role_name""")
                .param("ws", workspaceId).param("user", userId).param("role", role.name()).update();
    }
}
