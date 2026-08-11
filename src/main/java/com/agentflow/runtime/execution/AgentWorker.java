package com.agentflow.runtime.execution;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskStep;
import com.agentflow.runtime.task.domain.TaskLeaseLostException;
import com.agentflow.runtime.task.port.TaskRepository;
import com.agentflow.runtime.task.port.TaskStepRepository;
import com.agentflow.runtime.evaluation.TaskEvaluator;
import com.agentflow.runtime.observability.RuntimeMetrics;
import com.agentflow.runtime.outbox.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
public class AgentWorker {

    private static final Logger log = LoggerFactory.getLogger(AgentWorker.class);

    private final TaskQueue taskQueue;
    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final ToolRegistry toolRegistry;
    private final ModelClient modelClient;
    private final TaskEvaluator evaluator;
    private final OutboxRepository outboxRepository;
    private final TimedExecution timedExecution;
    private final WorkerExecutionPool workerPool;
    private final RuntimeMetrics metrics;
    private final ModelCallAuditRepository modelCallAuditRepository;
    private final AgentContentPolicy contentPolicy;
    private final TaskLeaseManager leaseManager;
    private final int dispatchBatchSize;
    private final long modelRetryBaseDelayMs;
    private final long modelRetryMaxDelayMs;
    private final TransactionTemplate transactions;
    private final Clock clock = Clock.systemUTC();

    public AgentWorker(TaskQueue taskQueue, TaskRepository taskRepository,
                       TaskStepRepository stepRepository, ToolRegistry toolRegistry,
                       ModelClient modelClient, TaskEvaluator evaluator,
                       OutboxRepository outboxRepository, TimedExecution timedExecution,
                       WorkerExecutionPool workerPool, RuntimeMetrics metrics,
                       ModelCallAuditRepository modelCallAuditRepository,
                       AgentContentPolicy contentPolicy,
                       TaskLeaseManager leaseManager,
                       PlatformTransactionManager transactionManager,
                       @Value("${agentflow.worker.dispatch-batch-size:32}") int dispatchBatchSize,
                       @Value("${agentflow.model.retry-base-delay-ms:250}") long modelRetryBaseDelayMs,
                       @Value("${agentflow.model.retry-max-delay-ms:5000}") long modelRetryMaxDelayMs) {
        this.taskQueue = taskQueue;
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.toolRegistry = toolRegistry;
        this.modelClient = modelClient;
        this.evaluator = evaluator;
        this.outboxRepository = outboxRepository;
        this.timedExecution = timedExecution;
        this.workerPool = workerPool;
        this.metrics = metrics;
        this.modelCallAuditRepository = modelCallAuditRepository;
        this.contentPolicy = contentPolicy;
        this.leaseManager = leaseManager;
        if (dispatchBatchSize < 1 || modelRetryBaseDelayMs < 1
                || modelRetryMaxDelayMs < modelRetryBaseDelayMs) {
            throw new IllegalArgumentException("Worker batch size and model retry delays are invalid");
        }
        this.dispatchBatchSize = dispatchBatchSize;
        this.modelRetryBaseDelayMs = modelRetryBaseDelayMs;
        this.modelRetryMaxDelayMs = modelRetryMaxDelayMs;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${agentflow.worker.poll-delay-ms:100}",
            initialDelayString = "${agentflow.worker.initial-delay-ms:0}")
    public void poll() {
        for (int i = 0; i < dispatchBatchSize; i++) {
            String taskId = taskQueue.poll().orElse(null);
            if (taskId == null) {
                return;
            }
            if (!workerPool.submit(() -> processSafely(taskId))) {
                metrics.workerRejected();
                log.warn("Worker execution pool is full; Outbox lease will redeliver taskId={}", taskId);
                return;
            }
        }
    }

    private void processSafely(String taskId) {
        try (MDC.MDCCloseable ignored = MDC.putCloseable("taskId", taskId)) {
            process(taskId);
        } catch (Exception exception) {
            log.error("Unexpected worker failure", exception);
        }
    }

    void process(String taskId) {
        AgentTask task = transactions.execute(ignored -> claim(taskId));
        if (task == null) {
            return;
        }
        leaseManager.track(taskId);
        try {
            runClaimedTask(task);
        } catch (TaskLeaseLostException exception) {
            log.warn("Stopped stale worker after lease loss ownerId={}", leaseManager.ownerId());
        } finally {
            leaseManager.release(taskId);
        }
    }

    private void runClaimedTask(AgentTask task) {
        String taskId = task.taskId();
        Instant deadline = task.createdAt().plusSeconds(task.timeoutSeconds());
        Instant started = clock.instant();
        Instant modelStarted = started;
        String toolName = null;
        List<ToolObservation> observations = new ArrayList<>();

        try {
            observations.addAll(successfulObservations(taskId));
            while (true) {
                transactions.executeWithoutResult(ignored -> {
                    task.transitionTo(TaskStatus.WAITING_MODEL, clock.instant());
                    leaseManager.updateOwned(task, clock.instant());
                });
                Duration modelBudget = remaining(deadline);
                List<ToolObservation> decisionContext = List.copyOf(observations);
                modelStarted = clock.instant();
                ModelCallResult modelCall = timedExecution.call("model decision", modelBudget,
                        () -> modelClient.decideWithUsage(task.goal(), decisionContext,
                                task.promptVersion(), modelBudget));
                leaseManager.assertAndRenew(taskId, clock.instant());
                Duration modelDuration = Duration.between(modelStarted, clock.instant());
                recordModelSuccess(task, modelCall, modelDuration);
                AgentDecision decision = modelCall.decision();
                metrics.agentDecision(decision.type().name().toLowerCase());
                metrics.modelCall(modelClient.name(), "succeeded", modelDuration,
                        modelCall.usage(), null);

                if (decision.type() == AgentDecision.Type.FINAL) {
                    String safeAnswer = contentPolicy.validateFinalAnswer(decision.answer());
                    transactions.executeWithoutResult(ignored -> {
                        task.transitionTo(TaskStatus.RUNNING, clock.instant());
                        task.complete(safeAnswer, clock.instant());
                        leaseManager.updateOwned(task, clock.instant());
                        evaluator.evaluate(task);
                    });
                    metrics.taskCompleted("succeeded", Duration.between(task.createdAt(), clock.instant()));
                    log.info("Task completed with steps={} retries={}", task.currentStep(), task.retryCount());
                    return;
                }

                if (task.currentStep() >= task.maxSteps()) {
                    metrics.stepBudgetExhausted();
                    throw new StepBudgetExceededException(task.maxSteps());
                }
                toolName = decision.toolName();
                String selectedTool = toolName;
                String toolInput = decision.toolInput();
                transactions.executeWithoutResult(ignored -> {
                    task.transitionTo(TaskStatus.RUNNING, clock.instant());
                    task.transitionTo(TaskStatus.WAITING_TOOL, clock.instant());
                    leaseManager.updateOwned(task, clock.instant());
                });

                injectFailureIfRequested(task);
                started = clock.instant();
                String toolOutput = timedExecution.call("tool execution", remaining(deadline),
                        () -> toolRegistry.required(selectedTool).execute(toolInput));
                leaseManager.assertAndRenew(taskId, clock.instant());
                String safeToolOutput = contentPolicy.validateObservation(toolOutput);
                Instant toolStarted = started;
                transactions.executeWithoutResult(ignored -> {
                    task.advanceStep(clock.instant());
                    stepRepository.insert(toolStep(task, selectedTool, toolInput, safeToolOutput,
                            "SUCCEEDED", toolStarted));
                    task.transitionTo(TaskStatus.RUNNING, clock.instant());
                    leaseManager.updateOwned(task, clock.instant());
                });
                observations.add(new ToolObservation(selectedTool, toolInput, safeToolOutput));
                metrics.toolCompleted(selectedTool);
            }
        } catch (ModelClientException exception) {
            leaseManager.assertAndRenew(taskId, clock.instant());
            Duration duration = Duration.between(modelStarted, clock.instant());
            recordModelFailure(task, exception, duration);
            metrics.modelCall(modelClient.name(), "failed", duration, ModelUsage.unknown(), exception.code());
            if (exception.retryable()) {
                Duration retryDelay = modelRetryDelay(task.retryCount());
                TaskStatus outcome = transactions.execute(
                        ignored -> retryOrFail(task, exception.code(), retryDelay));
                if (outcome == TaskStatus.QUEUED) {
                    metrics.taskRetried();
                } else {
                    metrics.taskCompleted("failed", Duration.between(task.createdAt(), clock.instant()));
                }
            } else {
                log.warn("Permanent model failure code={} httpStatus={}",
                        exception.code(), exception.httpStatus());
                failPermanently(taskId, null, modelStarted, exception.code(),
                        new IllegalStateException(exception.code()));
            }
        } catch (TemporaryExecutionException exception) {
            leaseManager.assertAndRenew(taskId, clock.instant());
            String failedTool = toolName;
            Instant failedStarted = started;
            TaskStatus outcome = transactions.execute(ignored -> {
                stepRepository.insert(toolStep(task, failedTool, task.goal(), exception.getMessage(),
                        "FAILED", failedStarted));
                return retryOrFail(task, exception.getCode());
            });
            if (outcome == TaskStatus.QUEUED) {
                metrics.taskRetried();
            } else if (outcome == TaskStatus.FAILED) {
                metrics.taskCompleted("failed", Duration.between(task.createdAt(), clock.instant()));
            }
        } catch (TaskDeadlineExceededException exception) {
            failPermanently(taskId, toolName, started, "TASK_TIMEOUT", exception);
        } catch (StepBudgetExceededException exception) {
            failPermanently(taskId, toolName, started, "STEP_BUDGET_EXCEEDED", exception);
        } catch (ContentPolicyViolationException exception) {
            failPermanently(taskId, toolName, started, "CONTENT_POLICY_VIOLATION", exception);
        } catch (RuntimeException exception) {
            failPermanently(taskId, toolName, started, "UNEXPECTED_WORKER_ERROR", exception);
        }
    }

    private List<ToolObservation> successfulObservations(String taskId) {
        List<ToolObservation> observations = new ArrayList<>();
        stepRepository.findByTaskId(taskId).stream()
                .filter(step -> step.actionType() == TaskActionType.TOOL)
                .filter(step -> "SUCCEEDED".equals(step.status()))
                .forEach(step -> observations.add(
                        new ToolObservation(step.toolName(), step.inputSummary(),
                                contentPolicy.validateObservation(step.outputSummary()))));
        return observations;
    }

    private void recordModelSuccess(AgentTask task, ModelCallResult call, Duration duration) {
        ModelUsage usage = call.usage();
        transactions.executeWithoutResult(ignored -> modelCallAuditRepository.insert(new ModelCallAudit(
                UUID.randomUUID().toString(), task.taskId(), modelClient.name(), "SUCCEEDED",
                call.decision().type().name(), usage.promptTokens(), usage.completionTokens(),
                usage.totalTokens(), Math.max(0, duration.toMillis()), null, false, clock.instant())));
    }

    private void recordModelFailure(AgentTask task, ModelClientException exception, Duration duration) {
        try {
            transactions.executeWithoutResult(ignored -> modelCallAuditRepository.insert(new ModelCallAudit(
                    UUID.randomUUID().toString(), task.taskId(), modelClient.name(), "FAILED", null,
                    0, 0, 0, Math.max(0, duration.toMillis()), exception.code(), exception.retryable(),
                    clock.instant())));
        } catch (RuntimeException auditFailure) {
            log.error("Could not persist failed model-call audit code={}", exception.code(), auditFailure);
        }
    }

    private AgentTask claim(String taskId) {
        Instant now = clock.instant();
        AgentTask task = leaseManager.claim(taskId, now).orElse(null);
        if (task != null) {
            outboxRepository.markConsumedForTask(taskId, now);
            metrics.claimSucceeded();
        } else {
            metrics.claimSkipped();
        }
        return task;
    }

    private void injectFailureIfRequested(AgentTask task) {
        if (task.failureMode() == FailureMode.WEATHER_TOOL_FAIL_ONCE && task.retryCount() == 0) {
            throw new TemporaryExecutionException("WEATHER_TIMEOUT", "Simulated weather timeout");
        }
        if (task.failureMode() == FailureMode.MODEL_TIMEOUT_ONCE && task.retryCount() == 0) {
            throw new TemporaryExecutionException("MODEL_TIMEOUT", "Simulated model timeout");
        }
        if (task.failureMode() == FailureMode.PERMANENT_TOOL_FAILURE) {
            throw new TemporaryExecutionException("TOOL_UNAVAILABLE", "Simulated permanent tool failure");
        }
        if (task.failureMode() == FailureMode.UNEXPECTED_WORKER_FAILURE) {
            throw new IllegalStateException("Simulated unexpected worker failure");
        }
    }

    private TaskStatus retryOrFail(AgentTask task, String errorCode) {
        return retryOrFail(task, errorCode, Duration.ZERO);
    }

    private TaskStatus retryOrFail(AgentTask task, String errorCode, Duration retryDelay) {
        if (task.retryCount() < task.maxRetries()) {
            task.recordRetry(errorCode, clock.instant());
            leaseManager.updateOwned(task, clock.instant());
            task.transitionTo(TaskStatus.QUEUED, clock.instant());
            leaseManager.updateOwned(task, clock.instant());
            outboxRepository.appendTaskDispatch(task.taskId(), clock.instant().plus(retryDelay));
            log.warn("Task scheduled for retry code={} retry={} delayMs={}",
                    errorCode, task.retryCount(), retryDelay.toMillis());
        } else {
            task.fail(errorCode, clock.instant());
            leaseManager.updateOwned(task, clock.instant());
            evaluator.evaluate(task);
            log.error("Task failed permanently code={}", errorCode);
        }
        return task.status();
    }

    private Duration modelRetryDelay(int completedRetries) {
        int shift = Math.min(completedRetries, 20);
        long multiplier = 1L << shift;
        long delay;
        try {
            delay = Math.multiplyExact(modelRetryBaseDelayMs, multiplier);
        } catch (ArithmeticException ignored) {
            delay = modelRetryMaxDelayMs;
        }
        return Duration.ofMillis(Math.min(delay, modelRetryMaxDelayMs));
    }

    private void failPermanently(String taskId, String toolName, Instant started,
                                 String errorCode, RuntimeException exception) {
        Instant failedTaskCreatedAt = transactions.execute(ignored -> {
            AgentTask persisted = taskRepository.findById(taskId).orElse(null);
            if (persisted == null || persisted.status().isTerminal()) {
                return null;
            }
            stepRepository.insert(failureStep(persisted, toolName, exception.getMessage(), started));
            persisted.fail(errorCode, clock.instant());
            leaseManager.updateOwned(persisted, clock.instant());
            evaluator.evaluate(persisted);
            return persisted.createdAt();
        });
        if (failedTaskCreatedAt != null) {
            metrics.taskCompleted("failed", Duration.between(failedTaskCreatedAt, clock.instant()));
        }
        log.error("Task failed permanently code={}", errorCode, exception);
    }

    private Duration remaining(Instant deadline) {
        return Duration.between(clock.instant(), deadline);
    }

    private TaskStep toolStep(AgentTask task, String toolName, String input, String output,
                              String status, Instant started) {
        long duration = Math.max(0, Duration.between(started, clock.instant()).toMillis());
        int sequence = "SUCCEEDED".equals(status) ? task.currentStep() : task.currentStep() + 1;
        return new TaskStep(UUID.randomUUID().toString(), task.taskId(), sequence,
                TaskActionType.TOOL, toolName, summarize(input, 2_000), summarize(output, 4_000),
                status, duration,
                task.retryCount(), clock.instant());
    }

    private TaskStep failureStep(AgentTask task, String toolName, String message, Instant started) {
        long duration = Math.max(0, Duration.between(started, clock.instant()).toMillis());
        String output = message == null || message.isBlank() ? "Unexpected worker failure" : message;
        return new TaskStep(UUID.randomUUID().toString(), task.taskId(), task.currentStep() + 1,
                TaskActionType.SYSTEM, toolName, summarize(task.goal(), 2_000), summarize(output, 4_000),
                "FAILED", duration,
                task.retryCount(), clock.instant());
    }

    private String summarize(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 1) + "…";
    }

    private static final class TemporaryExecutionException extends RuntimeException {
        private final String code;

        private TemporaryExecutionException(String code, String message) {
            super(message);
            this.code = code;
        }

        private String getCode() {
            return code;
        }
    }

    private static final class StepBudgetExceededException extends RuntimeException {
        private StepBudgetExceededException(int maxSteps) {
            super("Agent requested another tool after maxSteps=" + maxSteps);
        }
    }
}
