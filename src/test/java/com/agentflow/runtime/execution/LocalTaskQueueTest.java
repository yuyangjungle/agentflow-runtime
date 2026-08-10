package com.agentflow.runtime.execution;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalTaskQueueTest {

    @Test
    void rejectsNewTasksWhenBoundedQueueIsFull() {
        LocalTaskQueue queue = new LocalTaskQueue();
        for (int index = 0; index < 1_000; index++) {
            queue.publish("task-" + index);
        }

        assertThatThrownBy(() -> queue.publish("overflow"))
                .isInstanceOf(TaskQueueFullException.class)
                .hasMessageContaining("capacity=1000");
    }
}
