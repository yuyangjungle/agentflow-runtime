package com.agentflow.runtime.execution;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimedExecutionTest {

    private final TimedExecution timedExecution = new TimedExecution(1, 2);

    @AfterEach
    void closeExecutor() {
        timedExecution.close();
    }

    @Test
    void returnsAResultWithinTheBudget() {
        assertThat(timedExecution.call("fast stage", Duration.ofSeconds(1), () -> "done"))
                .isEqualTo("done");
    }

    @Test
    void cancelsAStageWhenTheTaskBudgetExpires() {
        long started = System.nanoTime();

        assertThatThrownBy(() -> timedExecution.call("slow stage", Duration.ofMillis(100), () -> {
            Thread.sleep(5_000);
            return "too late";
        })).isInstanceOf(TaskDeadlineExceededException.class)
                .hasMessageContaining("slow stage");

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
    }
}
