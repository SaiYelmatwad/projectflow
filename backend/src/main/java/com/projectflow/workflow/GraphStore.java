package com.projectflow.workflow;

import com.projectflow.common.ApiException;
import com.projectflow.workflow.Views.Edge;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Locks and graph SQL. Lock order is always: workflow advisory lock, then task rows. */
@Component
public class GraphStore {
    private final JdbcClient jdbc;

    public GraphStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Held by task changes; many may run at once. */
    public void lockShared(UUID workflowId) {
        jdbc.sql("SELECT pg_advisory_xact_lock_shared(hashtextextended(:id, 0))")
                .param("id", workflowId.toString()).query(rs -> {});
    }

    /** Held by edge and workflow status changes. Same key as the database trigger. */
    public void lockExclusive(UUID workflowId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:id, 0))")
                .param("id", workflowId.toString()).query(rs -> {});
    }

    /** Call only after taking a lock, so the value cannot change underneath. */
    public WorkflowStatus status(UUID workflowId) {
        return WorkflowStatus.valueOf(jdbc.sql("SELECT status FROM workflows WHERE id = :id")
                .param("id", workflowId).query(String.class).single());
    }

    public TaskStatus lockTask(UUID workflowId, UUID taskId) {
        return jdbc.sql("SELECT status FROM task_nodes WHERE id = :id AND workflow_id = :wf FOR NO KEY UPDATE")
                .param("id", taskId).param("wf", workflowId)
                .query(String.class).optional().map(TaskStatus::valueOf)
                .orElseThrow(() -> ApiException.notFound("Task not found in this workflow"));
    }

    public boolean reaches(UUID from, UUID to) {
        return jdbc.sql("""
                        WITH RECURSIVE reach (id) AS (
                            SELECT CAST(:from AS uuid)
                            UNION
                            SELECT e.successor_id FROM dependency_edges e JOIN reach r ON e.predecessor_id = r.id
                        )
                        SELECT EXISTS (SELECT 1 FROM reach WHERE id = :to)""")
                .param("from", from).param("to", to).query(Boolean.class).single();
    }

    public void insertEdge(UUID workflowId, UUID predecessor, UUID successor) {
        jdbc.sql("INSERT INTO dependency_edges (workflow_id, predecessor_id, successor_id) VALUES (:wf, :p, :s)")
                .param("wf", workflowId).param("p", predecessor).param("s", successor).update();
    }

    public boolean deleteEdge(UUID workflowId, UUID predecessor, UUID successor) {
        return jdbc.sql("""
                        DELETE FROM dependency_edges
                        WHERE workflow_id = :wf AND predecessor_id = :p AND successor_id = :s""")
                .param("wf", workflowId).param("p", predecessor).param("s", successor).update() == 1;
    }

    public List<Edge> edges(UUID workflowId) {
        return jdbc.sql("SELECT predecessor_id, successor_id FROM dependency_edges WHERE workflow_id = :wf")
                .param("wf", workflowId)
                .query((rs, n) -> new Edge(rs.getObject("predecessor_id", UUID.class),
                        rs.getObject("successor_id", UUID.class)))
                .list();
    }

    public List<UUID> successors(UUID taskId) {
        return jdbc.sql("SELECT successor_id FROM dependency_edges WHERE predecessor_id = :id ORDER BY successor_id")
                .param("id", taskId).query(UUID.class).list();
    }

    public void block(UUID taskId) {
        jdbc.sql("""
                UPDATE task_nodes SET status = 'BLOCKED', version = version + 1, updated_at = now()
                WHERE id = :id AND status = 'READY'""")
                .param("id", taskId).update();
    }

    /**
     * Moves BLOCKED candidates with no unfinished predecessor to READY and returns them.
     * Rows are locked first, so the UPDATE takes its snapshot after any competing commit.
     */
    public List<UUID> unblock(List<UUID> candidates) {
        if (candidates.isEmpty()) return List.of();
        jdbc.sql("SELECT id FROM task_nodes WHERE id IN (:ids) ORDER BY id FOR NO KEY UPDATE")
                .param("ids", candidates).query(UUID.class).list();
        return jdbc.sql("""
                        UPDATE task_nodes s SET status = 'READY', version = version + 1, updated_at = now()
                        WHERE s.id IN (:ids) AND s.status = 'BLOCKED'
                          AND NOT EXISTS (
                              SELECT 1 FROM dependency_edges e JOIN task_nodes p ON p.id = e.predecessor_id
                              WHERE e.successor_id = s.id AND p.status <> 'COMPLETED')
                        RETURNING s.id""")
                .param("ids", candidates).query(UUID.class).list();
    }

    public boolean hasOpenTasks(UUID workflowId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM task_nodes
                        WHERE workflow_id = :wf AND status NOT IN ('COMPLETED', 'CANCELLED'))""")
                .param("wf", workflowId).query(Boolean.class).single();
    }
}
