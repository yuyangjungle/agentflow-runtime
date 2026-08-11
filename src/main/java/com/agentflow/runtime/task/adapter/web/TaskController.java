package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.port.TaskStepRepository;
import com.agentflow.runtime.execution.ModelCallAuditRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskApplicationService taskService;
    private final TaskStepRepository stepRepository;
    private final ModelCallAuditRepository modelCallAuditRepository;

    public TaskController(TaskApplicationService taskService, TaskStepRepository stepRepository,
                          ModelCallAuditRepository modelCallAuditRepository) {
        this.taskService = taskService;
        this.stepRepository = stepRepository;
        this.modelCallAuditRepository = modelCallAuditRepository;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<TaskResponse> create(@Valid @RequestBody CreateTaskRequest request) {
        CreateTaskCommand command = new CreateTaskCommand(
                request.requestId(), request.userId(), request.goal(),
                request.maxSteps() == null ? 4 : request.maxSteps(),
                request.timeoutSeconds() == null ? 60 : request.timeoutSeconds(),
                request.failureMode() == null ? FailureMode.NONE : request.failureMode(),
                request.promptVersion());
        return Mono.fromCallable(() -> TaskResponse.from(taskService.create(command)))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/{taskId}")
    public Mono<TaskResponse> get(@PathVariable String taskId) {
        return Mono.fromCallable(() -> TaskResponse.from(taskService.get(taskId)))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/{taskId}/steps")
    public Mono<List<TaskStepResponse>> steps(@PathVariable String taskId) {
        return Mono.fromCallable(() -> {
                    taskService.get(taskId);
                    return stepRepository.findByTaskId(taskId).stream().map(TaskStepResponse::from).toList();
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/{taskId}/model-calls")
    public Mono<List<ModelCallAuditResponse>> modelCalls(@PathVariable String taskId) {
        return Mono.fromCallable(() -> {
                    taskService.get(taskId);
                    return modelCallAuditRepository.findByTaskId(taskId).stream()
                            .map(ModelCallAuditResponse::from).toList();
                })
                .subscribeOn(Schedulers.boundedElastic());
    }
}
