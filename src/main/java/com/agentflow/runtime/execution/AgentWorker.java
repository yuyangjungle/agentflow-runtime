package com.agentflow.runtime.execution;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskStep;
import com.agentflow.runtime.task.port.TaskRepository;
import com.agentflow.runtime.task.port.TaskStepRepository;
import com.agentflow.runtime.evaluation.TaskEvaluator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
    private final Clock clock = Clock.systemUTC();

    public AgentWorker(TaskQueue taskQueue, TaskRepository taskRepository,
                       TaskStepRepository stepRepository, ToolRegistry toolRegistry,
                       ModelClient modelClient, TaskEvaluator evaluator) {
        this.taskQueue = taskQueue;
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.toolRegistry = toolRegistry;
        this.modelClient = modelClient;
        this.evaluator = evaluator;
    }

    @Scheduled(fixedDelayString = "${agentflow.worker.poll-delay-ms:100}")
    public void poll() {
        taskQueue.poll().ifPresent(this::processSafely);
    }

    private void processSafely(String taskId) {
        try (MDC.MDCCloseable ignored = MDC.putCloseable("taskId", taskId)) {
            process(taskId);
        } catch (Exception exception) {
            log.error("Unexpected worker failure", exception);
        }
    }

    @Transactional
    void process(String taskId) {
        AgentTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null || task.status().isTerminal() || task.status() != TaskStatus.QUEUED) {
            return;
        }

        Instant now = clock.instant();
        task.transitionTo(TaskStatus.RUNNING, now);
        taskRepository.update(task);

        String toolName = modelClient.chooseTool(task.goal());
        task.transitionTo(TaskStatus.WAITING_TOOL, clock.instant());
        taskRepository.update(task);
        Instant started = clock.instant();

        try {
            injectFailureIfRequested(task);
            String toolOutput = toolRegistry.required(toolName).execute(task.goal());
            task.advanceStep(clock.instant());
            stepRepository.insert(step(task, toolName, task.goal(), toolOutput, "SUCCEEDED", started));
            task.transitionTo(TaskStatus.RUNNING, clock.instant());
            String answer = modelClient.generateAnswer(task.goal(), toolName, toolOutput, task.promptVersion());
            task.complete(answer, clock.instant());
            taskRepository.update(task);
            evaluator.evaluate(task);
            log.info("Task completed with tool={} steps={} retries={}", toolName, task.currentStep(), task.retryCount());
        } catch (TemporaryExecutionException exception) {
            stepRepository.insert(step(task, toolName, task.goal(), exception.getMessage(), "FAILED", started));
            retryOrFail(task, exception.getCode());
        }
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
    }

    private void retryOrFail(AgentTask task, String errorCode) {
        if (task.retryCount() < task.maxRetries()) {
            task.recordRetry(errorCode, clock.instant());
            taskRepository.update(task);
            task.transitionTo(TaskStatus.QUEUED, clock.instant());
            taskRepository.update(task);
            taskQueue.publish(task.taskId());
            log.warn("Task scheduled for retry code={} retry={}", errorCode, task.retryCount());
        } else {
            task.fail(errorCode, clock.instant());
            taskRepository.update(task);
            evaluator.evaluate(task);
            log.error("Task failed permanently code={}", errorCode);
        }
    }

    private TaskStep step(AgentTask task, String toolName, String input, String output,
                          String status, Instant started) {
        long duration = Math.max(0, Duration.between(started, clock.instant()).toMillis());
        int sequence = "SUCCEEDED".equals(status) ? task.currentStep() : task.currentStep() + 1;
        return new TaskStep(UUID.randomUUID().toString(), task.taskId(), sequence,
                TaskActionType.TOOL, toolName, input, output, status, duration,
                task.retryCount(), clock.instant());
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
}
