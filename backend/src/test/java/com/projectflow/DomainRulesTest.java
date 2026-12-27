package com.projectflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.projectflow.access.Role;
import com.projectflow.workflow.TaskStatus;
import org.junit.jupiter.api.Test;

/** Plain unit tests: no Spring, no Docker. */
class DomainRulesTest {
    @Test
    void terminalStatesAllowNoFurtherMoves() {
        for (TaskStatus next : TaskStatus.values()) {
            assertThat(TaskStatus.COMPLETED.canMoveTo(next)).isFalse();
            assertThat(TaskStatus.CANCELLED.canMoveTo(next)).isFalse();
        }
    }

    @Test
    void blockedTaskCannotBeStarted() {
        assertThat(TaskStatus.BLOCKED.canMoveTo(TaskStatus.IN_PROGRESS)).isFalse();
        assertThat(TaskStatus.BLOCKED.canMoveTo(TaskStatus.READY)).isFalse();
    }

    @Test
    void rolesAreOrderedByPrivilege() {
        assertThat(Role.OWNER.atLeast(Role.ADMIN)).isTrue();
        assertThat(Role.VIEWER.atLeast(Role.MEMBER)).isFalse();
    }
}
