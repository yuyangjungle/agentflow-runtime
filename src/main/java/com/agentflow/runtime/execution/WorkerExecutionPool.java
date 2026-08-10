package com.agentflow.runtime.execution;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class WorkerExecutionPool {

    private final ThreadPoolExecutor executor;

    public WorkerExecutionPool(
            @Value("${agentflow.worker.threads:4}") int threads,
            @Value("${agentflow.worker.queue-capacity:128}") int queueCapacity) {
        if (threads < 1 || queueCapacity < 1) {
            throw new IllegalArgumentException("Worker pool size and queue capacity must be positive");
        }
        this.executor = new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity), threadFactory(), new ThreadPoolExecutor.AbortPolicy());
    }

    public boolean submit(Runnable work) {
        try {
            executor.execute(work);
            return true;
        } catch (RejectedExecutionException exception) {
            return false;
        }
    }

    public int activeCount() {
        return executor.getActiveCount();
    }

    public int queueDepth() {
        return executor.getQueue().size();
    }

    @PreDestroy
    public void close() {
        executor.shutdownNow();
    }

    private ThreadFactory threadFactory() {
        AtomicInteger sequence = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "agent-worker-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
