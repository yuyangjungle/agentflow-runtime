package com.agentflow.runtime.execution;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskStep;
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
    private final int dispatchBatchSize;
    private final TransactionTemplate transactions;
    private final Clock clock = Clock.systemUTC();

    public AgentWorker(TaskQueue taskQueue, TaskRepository taskRepository,
                       TaskStepRepository stepRepository, ToolRegistry toolRegistry,
                       ModelClient modelClient, TaskEvaluator evaluator,
                       OutboxRepository outboxRepository, TimedExecution timedExecution,
                       WorkerExecutionPool workerPool, RuntimeMetrics metrics,
                       PlatformTransactionManager transactionManager,
                       @Value("${agentflow.worker.dispatch-batch-size:32}") int dispatchBatchSize) {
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
        if (dispatchBatchSize < 1) {
            throw new IllegalArgumentException("Worker dispatch batch size must be positive");
        }
        this.dispatchBatchSize = dispatchBatchSize;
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

        Instant deadline = task.createdAt().plusSeconds(task.timeoutSeconds());
        Instant started = clock.instant();
        String toolName = null;
        List<ToolObservation> observations = successfulObservations(taskId);

        try {
            while (true) {
                transactions.executeWithoutResult(ignored -> {
                    task.transitionTo(TaskStatus.WAITING_MODEL, clock.instant());
                    taskRepository.update(task);
                });
                Duration modelBudget = remaining(deadline);
                List<ToolObservation> decisionContext = List.copyOf(observations);
                AgentDecision decision = timedExecution.call("model decision", modelBudget,
                        () -> modelClient.decide(task.goal(), decisionContext,
                                task.promptVersion(), modelBudget));
                metrics.agentDecision(decision.type().name().toLowerCase());

                if (decision.type() == AgentDecision.Type.FINAL) {
                    transactions.executeWithoutResult(ignored -> {
                        task.transitionTo(TaskStatus.RUNNING, clock.instant());
                        task.complete(decision.answer(), clock.instant());
                        taskRepository.update(task);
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
                    taskRepository.update(task);
                });

                injectFailureIfRequested(task);
                started = clock.instant();
                String toolOutput = timedExecution.call("tool execution", remaining(deadline),
                        () -> toolRegistry.required(selectedTool).execute(toolInput));
                Instant toolStarted = started;
                transactions.executeWithoutResult(ignored -> {
                    task.advanceStep(clock.instant());
                    stepRepository.insert(toolStep(task, selectedTool, toolInput, toolOutput,
                            "SUCCEEDED", toolStarted));
                    task.transitionTo(TaskStatus.RUNNING, clock.instant());
                    taskRepository.update(task);
                });
                observations.add(new ToolObservation(selectedTool, toolInput, toolOutput));
                metrics.toolCompleted(selectedTool);
            }
        } catch (TemporaryExecutionException exception) {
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
                        new ToolObservation(step.toolName(), step.inputSummary(), step.outputSummary())));
        return observations;
    }

    private AgentTask claim(String taskId) {
        Instant now = clock.instant();
        AgentTask task = taskRepository.claimQueued(taskId, now).orElse(null);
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
        if (task.retryCount() < task.maxRetries()) {
            task.recordRetry(errorCode, clock.instant());
            taskRepository.update(task);
            task.transitionTo(TaskStatus.QUEUED, clock.instant());
            taskRepository.update(task);
            outboxRepository.appendTaskDispatch(task.taskId(), clock.instant());
            log.warn("Task scheduled for retry code={} retry={}", errorCode, task.retryCount());
        } else {
            task.fail(errorCode, clock.instant());
            taskRepository.update(task);
            evaluator.evaluate(task);
            log.error("Task failed permanently code={}", errorCode);
        }
        return task.status();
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
            taskRepository.update(persisted);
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
