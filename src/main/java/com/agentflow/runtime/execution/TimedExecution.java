package com.agentflow.runtime.execution;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class TimedExecution {

    private final ThreadPoolExecutor executor;

    public TimedExecution(
            @Value("${agentflow.worker.execution-threads:4}") int threads,
            @Value("${agentflow.worker.execution-queue-capacity:32}") int queueCapacity) {
        if (threads < 1 || queueCapacity < 1) {
            throw new IllegalArgumentException("Execution pool size and queue capacity must be positive");
        }
        this.executor = new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                daemonThreadFactory(),
                new ThreadPoolExecutor.AbortPolicy());
    }

    public <T> T call(String stage, Duration remaining, Callable<T> action) {
        if (remaining.isZero() || remaining.isNegative()) {
            throw new TaskDeadlineExceededException(stage);
        }

        Future<T> future = executor.submit(action);
        try {
            return future.get(remaining.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw new TaskDeadlineExceededException(stage);
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Worker interrupted during " + stage, exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Execution failed during " + stage, cause);
        }
    }

    @PreDestroy
    public void close() {
        executor.shutdownNow();
    }

    private ThreadFactory daemonThreadFactory() {
        AtomicInteger sequence = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, "agent-execution-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
