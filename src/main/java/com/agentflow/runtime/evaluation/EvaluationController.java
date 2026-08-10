package com.agentflow.runtime.evaluation;

import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.application.TaskNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@RestController
@RequestMapping("/api/v1")
public class EvaluationController {

    private final TaskApplicationService taskService;
    private final EvaluationRepository evaluationRepository;
    private final BadCaseRepository badCaseRepository;

    public EvaluationController(TaskApplicationService taskService, EvaluationRepository evaluationRepository,
                                BadCaseRepository badCaseRepository) {
        this.taskService = taskService;
        this.evaluationRepository = evaluationRepository;
        this.badCaseRepository = badCaseRepository;
    }

    @GetMapping("/tasks/{taskId}/evaluation")
    public Mono<EvaluationResult> evaluation(@PathVariable String taskId) {
        return Mono.fromCallable(() -> {
            taskService.get(taskId);
            return evaluationRepository.findByTaskId(taskId)
                    .orElseThrow(() -> new TaskNotFoundException("evaluation-for-" + taskId));
        }).subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/bad-cases")
    public Mono<java.util.List<BadCase>> badCases() {
        return Mono.fromCallable(badCaseRepository::findAll).subscribeOn(Schedulers.boundedElastic());
    }
}
