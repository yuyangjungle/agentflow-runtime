package com.agentflow.runtime.task.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskTest {

    private static final Instant T0 = Instant.parse("2026-08-10T12:00:00Z");

    @Test
    void followsHappyPathToSuccess() {
        AgentTask task = newTask(4, 2);

        task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(1));
        task.transitionTo(TaskStatus.RUNNING, T0.plusSeconds(2));
        task.transitionTo(TaskStatus.WAITING_TOOL, T0.plusSeconds(3));
        task.advanceStep(T0.plusSeconds(4));
        task.transitionTo(TaskStatus.RUNNING, T0.plusSeconds(5));
        task.complete("杭州明天有雨，建议携带雨具。", T0.plusSeconds(6));

        assertThat(task.status()).isEqualTo(TaskStatus.SUCCEEDED);
        assertThat(task.currentStep()).isEqualTo(1);
        assertThat(task.result()).contains("雨具");
        assertThat(task.errorCode()).isNull();
    }

    @Test
    void rejectsIllegalTransition() {
        AgentTask task = newTask(4, 2);

        assertThatThrownBy(() -> task.transitionTo(TaskStatus.SUCCEEDED, T0.plusSeconds(1)))
                .isInstanceOf(InvalidTaskTransitionException.class)
                .hasMessageContaining("CREATED")
                .hasMessageContaining("SUCCEEDED");
    }

    @Test
    void retriesTemporaryFailureWithinBudget() {
        AgentTask task = newTask(4, 2);
        task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(1));
        task.transitionTo(TaskStatus.RUNNING, T0.plusSeconds(2));
        task.transitionTo(TaskStatus.WAITING_TOOL, T0.plusSeconds(3));

        task.recordRetry("WEATHER_TIMEOUT", T0.plusSeconds(4));
        task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(5));

        assertThat(task.retryCount()).isEqualTo(1);
        assertThat(task.status()).isEqualTo(TaskStatus.QUEUED);
        assertThat(task.errorCode()).isEqualTo("WEATHER_TIMEOUT");
    }

    @Test
    void enforcesStepBudget() {
        AgentTask task = newTask(1, 2);
        task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(1));
        task.transitionTo(TaskStatus.RUNNING, T0.plusSeconds(2));
        task.advanceStep(T0.plusSeconds(3));

        assertThatThrownBy(() -> task.advanceStep(T0.plusSeconds(4)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("maxSteps=1");
    }

    @Test
    void terminalTaskCannotBeRestartedSilently() {
        AgentTask task = newTask(4, 2);
        task.transitionTo(TaskStatus.CANCELLED, T0.plusSeconds(1));

        assertThat(task.status().isTerminal()).isTrue();
        assertThatThrownBy(() -> task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(2)))
                .isInstanceOf(InvalidTaskTransitionException.class);
    }

    @Test
    void failedTaskIsAnIrreversibleTerminalState() {
        AgentTask task = newTask(4, 2);
        task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(1));
        task.transitionTo(TaskStatus.RUNNING, T0.plusSeconds(2));
        task.fail("PERMANENT_ERROR", T0.plusSeconds(3));

        assertThat(task.status().isTerminal()).isTrue();
        assertThatThrownBy(() -> task.transitionTo(TaskStatus.QUEUED, T0.plusSeconds(4)))
                .isInstanceOf(InvalidTaskTransitionException.class);
    }

    private AgentTask newTask(int maxSteps, int maxRetries) {
        return new AgentTask(
                "task-1",
                "request-1",
                "user-1",
                "查询杭州天气并给出建议",
                maxSteps,
                maxRetries,
                60,
                FailureMode.NONE,
                "travel-agent:1.0.0",
                "mock-model",
                T0);
    }
}
