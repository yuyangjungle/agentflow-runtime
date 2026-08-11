package com.agentflow.runtime.observability;

import com.agentflow.runtime.execution.TaskQueue;
import com.agentflow.runtime.execution.WorkerExecutionPool;
import com.agentflow.runtime.execution.ModelUsage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RuntimeMetrics {

    private final MeterRegistry registry;
    private final Counter tasksAccepted;
    private final Counter idempotentHits;
    private final Counter claimsSucceeded;
    private final Counter claimsSkipped;
    private final Counter taskRetries;
    private final Counter workerRejections;
    private final Counter relayAttempts;
    private final Counter relayRedeliveries;
    private final Counter relayFailures;
    private final Counter recoveredTasks;
    private final Counter stepBudgetExhaustions;
    private final Counter leaseRenewals;
    private final Counter leaseLosses;

    public RuntimeMetrics(MeterRegistry registry, TaskQueue taskQueue, WorkerExecutionPool workerPool) {
        this.registry = registry;
        this.tasksAccepted = registry.counter("agentflow.tasks.accepted");
        this.idempotentHits = registry.counter("agentflow.tasks.idempotent.hits");
        this.claimsSucceeded = registry.counter("agentflow.tasks.claims", "result", "succeeded");
        this.claimsSkipped = registry.counter("agentflow.tasks.claims", "result", "skipped");
        this.taskRetries = registry.counter("agentflow.tasks.retries");
        this.workerRejections = registry.counter("agentflow.worker.submissions", "result", "rejected");
        this.relayAttempts = registry.counter("agentflow.outbox.relay.attempts");
        this.relayRedeliveries = registry.counter("agentflow.outbox.relay.redeliveries");
        this.relayFailures = registry.counter("agentflow.outbox.relay.failures");
        this.recoveredTasks = registry.counter("agentflow.tasks.recovered");
        this.stepBudgetExhaustions = registry.counter("agentflow.agent.step.budget.exhaustions");
        this.leaseRenewals = registry.counter("agentflow.worker.lease.renewals");
        this.leaseLosses = registry.counter("agentflow.worker.lease.losses");
        Gauge.builder("agentflow.queue.depth", taskQueue, TaskQueue::depth).register(registry);
        Gauge.builder("agentflow.worker.active", workerPool, WorkerExecutionPool::activeCount).register(registry);
        Gauge.builder("agentflow.worker.queue.depth", workerPool, WorkerExecutionPool::queueDepth).register(registry);
    }

    public void taskAccepted() { tasksAccepted.increment(); }
    public void idempotentHit() { idempotentHits.increment(); }
    public void claimSucceeded() { claimsSucceeded.increment(); }
    public void claimSkipped() { claimsSkipped.increment(); }
    public void taskRetried() { taskRetries.increment(); }
    public void workerRejected() { workerRejections.increment(); }
    public void relayAttempted(boolean redelivery) {
        relayAttempts.increment();
        if (redelivery) relayRedeliveries.increment();
    }
    public void relayFailed() { relayFailures.increment(); }
    public void tasksRecovered(int count) { recoveredTasks.increment(count); }
    public void agentDecision(String type) {
        registry.counter("agentflow.agent.decisions", "type", type).increment();
    }
    public void toolCompleted(String toolName) {
        registry.counter("agentflow.agent.tool.calls", "tool", toolName, "outcome", "succeeded").increment();
    }
    public void stepBudgetExhausted() { stepBudgetExhaustions.increment(); }
    public void leaseRenewed() { leaseRenewals.increment(); }
    public void leaseLost() { leaseLosses.increment(); }

    public void modelCall(String model, String outcome, Duration duration, ModelUsage usage,
                          String errorCode) {
        Timer.builder("agentflow.model.calls")
                .tag("model", model)
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(registry)
                .record(duration);
        registry.counter("agentflow.model.tokens", "model", model, "type", "prompt")
                .increment(usage.promptTokens());
        registry.counter("agentflow.model.tokens", "model", model, "type", "completion")
                .increment(usage.completionTokens());
        if (errorCode != null) {
            registry.counter("agentflow.model.errors", "model", model, "code", errorCode).increment();
        }
    }

    public void taskCompleted(String outcome, Duration endToEnd) {
        Timer.builder("agentflow.tasks.completion")
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(registry)
                .record(endToEnd);
    }
}
