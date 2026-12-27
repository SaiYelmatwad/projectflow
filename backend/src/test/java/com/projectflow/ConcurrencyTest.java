package com.projectflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.projectflow.common.ApiException;
import com.projectflow.idempotency.IdempotencyService;
import com.projectflow.workflow.TaskService;
import com.projectflow.workflow.TaskStatus;
import com.projectflow.workflow.Views.TaskView;
import com.projectflow.workflow.WorkflowService;
import com.projectflow.workflow.WorkflowStatus;
import com.projectflow.workspace.WorkspaceService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;

class ConcurrencyTest extends AbstractIntegrationTest {
    private record Outcome<T>(T value, Throwable error) {}

    @Autowired WorkspaceService workspaces;
    @Autowired WorkflowService workflows;
    @Autowired TaskService tasks;
    @Autowired IdempotencyService idempotency;

    UUID user;
    UUID workflow;

    @BeforeEach
    void setUp() {
        user = newUser();
        workflow = workflows.create(user, workspaces.create(user, "ws").id(), "wf").id();
    }

    @Test
    void onlyOneOfManyIdenticalTransitionsWins() throws Exception {
        TaskView task = task("a");
        workflows.changeStatus(user, workflow, WorkflowStatus.ACTIVE, 0);

        var outcomes = race(8, () -> tasks.transition(user, task.id(), TaskStatus.IN_PROGRESS, task.version()));

        assertThat(outcomes).filteredOn(o -> o.error() == null).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o.error() != null).allSatisfy(o ->
                assertThat(o.error()).isInstanceOfAny(ApiException.class, OptimisticLockingFailureException.class));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE task_id = :id AND action = 'TASK_STATUS'")
                .param("id", task.id()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void concurrentRetriesWithOneKeyRunTheWorkOnce() throws Exception {
        String key = UUID.randomUUID().toString();

        var outcomes = race(8, () ->
                idempotency.execute(user, key, "op", "body", TaskView.class, 201, () -> task("a")));

        assertThat(outcomes).allSatisfy(o -> assertThat(o.error()).isNull());
        assertThat(outcomes).filteredOn(o -> !o.value().replayed()).hasSize(1);
        assertThat(workflows.ready(workflow)).hasSize(1);
    }

    @RepeatedTest(10)
    void opposingEdgesCannotBothBeAdded() throws Exception {
        UUID a = task("a").id();
        UUID b = task("b").id();

        var outcomes = race(List.of(
                () -> { workflows.addEdge(user, workflow, a, b); return true; },
                () -> { workflows.addEdge(user, workflow, b, a); return true; }));

        assertThat(outcomes).filteredOn(o -> o.error() == null).hasSize(1);
        assertThat(workflows.graph(workflow).edges()).hasSize(1);
    }

    private TaskView task(String title) {
        return tasks.create(user, workflow, title, null, (short) 0, null);
    }

    private static <T> List<Outcome<T>> race(int threads, Callable<T> work) throws Exception {
        List<Callable<T>> all = new ArrayList<>();
        for (int i = 0; i < threads; i++) all.add(work);
        return race(all);
    }

    /** Releases all callers at once and records how each one ended. */
    private static <T> List<Outcome<T>> race(List<Callable<T>> work) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(work.size())) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : work) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Outcome<T>> outcomes = new ArrayList<>();
            for (Future<T> future : futures) {
                try {
                    outcomes.add(new Outcome<>(future.get(20, TimeUnit.SECONDS), null));
                } catch (ExecutionException e) {
                    outcomes.add(new Outcome<>(null, e.getCause()));
                }
            }
            return outcomes;
        }
    }
}
