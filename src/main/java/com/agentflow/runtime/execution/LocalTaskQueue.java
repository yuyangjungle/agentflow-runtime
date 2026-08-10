package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

@Component
public class LocalTaskQueue implements TaskQueue {

    private static final int CAPACITY = 1_000;
    private final BlockingQueue<String> queue = new ArrayBlockingQueue<>(CAPACITY);

    @Override
    public void publish(String taskId) {
        if (!queue.offer(taskId)) {
            throw new TaskQueueFullException(CAPACITY);
        }
    }

    @Override
    public Optional<String> poll() {
        return Optional.ofNullable(queue.poll());
    }

    @Override
    public int depth() {
        return queue.size();
    }
}
