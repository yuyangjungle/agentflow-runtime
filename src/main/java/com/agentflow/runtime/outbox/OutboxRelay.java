package com.agentflow.runtime.outbox;

import com.agentflow.runtime.execution.TaskQueue;
import com.agentflow.runtime.observability.RuntimeMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private final OutboxRepository outboxRepository;
    private final TaskQueue taskQueue;
    private final Duration acknowledgementTimeout;
    private final int batchSize;
    private final Clock clock;
    private final RuntimeMetrics metrics;

    @Autowired
    public OutboxRelay(OutboxRepository outboxRepository, TaskQueue taskQueue,
                       @Value("${agentflow.outbox.acknowledgement-timeout-ms:5000}") long acknowledgementTimeoutMs,
                       @Value("${agentflow.outbox.batch-size:100}") int batchSize,
                       RuntimeMetrics metrics) {
        this(outboxRepository, taskQueue, Duration.ofMillis(acknowledgementTimeoutMs), batchSize,
                Clock.systemUTC(), metrics);
    }

    OutboxRelay(OutboxRepository outboxRepository, TaskQueue taskQueue,
                Duration acknowledgementTimeout, int batchSize, Clock clock, RuntimeMetrics metrics) {
        this.outboxRepository = outboxRepository;
        this.taskQueue = taskQueue;
        this.acknowledgementTimeout = acknowledgementTimeout;
        this.batchSize = batchSize;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${agentflow.outbox.relay-delay-ms:100}",
            initialDelayString = "${agentflow.outbox.initial-delay-ms:0}")
    public void relay() {
        Instant now = clock.instant();
        for (OutboxEvent event : outboxRepository.findDue(now, batchSize)) {
            dispatch(event);
        }
    }

    private void dispatch(OutboxEvent event) {
        Instant now = clock.instant();
        metrics.relayAttempted(event.status() == OutboxStatus.DISPATCHED);
        try {
            taskQueue.publish(event.taskId());
            outboxRepository.markDispatched(event.eventId(), now, now.plus(acknowledgementTimeout));
        } catch (RuntimeException exception) {
            metrics.relayFailed();
            Duration retryDelay = retryDelay(event.attemptCount());
            outboxRepository.markFailed(event.eventId(), exception.getMessage(), now.plus(retryDelay));
            log.warn("Outbox dispatch failed eventId={} taskId={} retryInMs={}",
                    event.eventId(), event.taskId(), retryDelay.toMillis(), exception);
        }
    }

    private Duration retryDelay(int attemptCount) {
        long multiplier = 1L << Math.min(attemptCount, 6);
        return Duration.ofMillis(Math.min(5_000, 100 * multiplier));
    }
}
