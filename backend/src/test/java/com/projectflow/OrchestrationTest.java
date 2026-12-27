package com.projectflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.projectflow.common.ApiException;
import com.projectflow.idempotency.IdempotencyService;
import com.projectflow.workflow.TaskService;
import com.projectflow.workflow.TaskStatus;
import com.projectflow.workflow.Views.TaskView;
import com.projectflow.workflow.WorkflowService;
import com.projectflow.workflow.WorkflowStatus;
import com.projectflow.workspace.WorkspaceService;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OrchestrationTest extends AbstractIntegrationTest {
    @Autowired WorkspaceService workspaces;
    @Autowired WorkflowService workflows;
    @Autowired TaskService tasks;
    @Autowired IdempotencyService idempotency;

    UUID user;
    UUID workflow;

    @BeforeEach
    void setUp() {
        user = newUser();
        UUID workspace = workspaces.create(user, "ws").id();
        workflow = workflows.create(user, workspace, "wf").id();
    }

    @Test
    void rejectsCycles() {
        TaskView a = task("a");
        TaskView b = task("b");
        workflows.addEdge(user, workflow, a.id(), b.id());
        assertThatThrownBy(() -> workflows.addEdge(user, workflow, b.id(), a.id()))
                .isInstanceOf(ApiException.class).hasMessageContaining("cycle");
    }

    @RepeatedTest(10)
    void concurrentPredecessorsUnblockTheSuccessor() throws Exception {
        TaskView a = task("a");
        TaskView b = task("b");
        TaskView c = task("c");
        workflows.addEdge(user, workflow, a.id(), c.id());
        workflows.addEdge(user, workflow, b.id(), c.id());
        workflows.changeStatus(user, workflow, WorkflowStatus.ACTIVE, 0);
        TaskView a2 = tasks.transition(user, a.id(), TaskStatus.IN_PROGRESS, a.version());
        TaskView b2 = tasks.transition(user, b.id(), TaskStatus.IN_PROGRESS, b.version());

        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> tasks.transition(user, a.id(), TaskStatus.COMPLETED, a2.version())),
                CompletableFuture.runAsync(() -> tasks.transition(user, b.id(), TaskStatus.COMPLETED, b2.version())))
                .get(10, TimeUnit.SECONDS);

        assertThat(workflows.ready(workflow)).extracting(TaskView::id).containsExactly(c.id());
    }

    @Test
    void retryWithSameKeyDoesNotRepeatTheWork() {
        String key = UUID.randomUUID().toString();
        var first = idempotency.execute(user, key, "op", "body", TaskView.class, 201, () -> task("a"));
        var second = idempotency.execute(user, key, "op", "body", TaskView.class, 201, () -> task("a"));
        assertThat(second.replayed()).isTrue();
        assertThat(second.body().id()).isEqualTo(first.body().id());
        assertThat(workflows.ready(workflow)).hasSize(1);
    }

    private TaskView task(String title) {
        return tasks.create(user, workflow, title, null, (short) 0, null);
    }
}
