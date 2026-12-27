package com.projectflow.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Append-only. Callers write inside the same transaction as the change. */
@Component
public class AuditLog {
    public record Entry(long id, UUID workflowId, UUID taskId, UUID actorId, String action,
                        String fromStatus, String toStatus, String details, Instant createdAt) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public AuditLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(UUID workspaceId, UUID workflowId, UUID taskId, UUID actorId, String action,
                       Enum<?> from, Enum<?> to, Map<String, ?> details) {
        jdbc.sql("""
                        INSERT INTO audit_log (workspace_id, workflow_id, task_id, actor_id, action,
                                               from_status, to_status, details)
                        VALUES (:ws, :wf, :task, :actor, :action, :from, :to, CAST(:details AS jsonb))""")
                .param("ws", workspaceId).param("wf", workflowId).param("task", taskId)
                .param("actor", actorId).param("action", action)
                .param("from", from == null ? null : from.name())
                .param("to", to == null ? null : to.name())
                .param("details", json.writeValueAsString(details))
                .update();
    }

    public List<Entry> forWorkflow(UUID workflowId) {
        return query("workflow_id", workflowId);
    }

    public List<Entry> forWorkspace(UUID workspaceId) {
        return query("workspace_id", workspaceId);
    }

    // column is always one of the two constants above, never user input
    private List<Entry> query(String column, UUID id) {
        return jdbc.sql("SELECT * FROM audit_log WHERE " + column + " = :id ORDER BY id DESC LIMIT 200")
                .param("id", id)
                .query((rs, n) -> new Entry(rs.getLong("id"), rs.getObject("workflow_id", UUID.class),
                        rs.getObject("task_id", UUID.class), rs.getObject("actor_id", UUID.class),
                        rs.getString("action"), rs.getString("from_status"), rs.getString("to_status"),
                        rs.getString("details"), rs.getTimestamp("created_at").toInstant()))
                .list();
    }
}
