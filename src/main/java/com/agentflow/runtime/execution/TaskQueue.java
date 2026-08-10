package com.agentflow.runtime.execution;

import java.util.Optional;

public interface TaskQueue {

    void publish(String taskId);

    Optional<String> poll();

    int depth();
}
