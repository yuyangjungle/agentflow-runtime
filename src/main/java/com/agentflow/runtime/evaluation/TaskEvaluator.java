package com.agentflow.runtime.evaluation;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskStep;
import com.agentflow.runtime.task.port.TaskStepRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
public class TaskEvaluator {

    private final TaskStepRepository stepRepository;
    private final EvaluationRepository evaluationRepository;
    private final BadCaseRepository badCaseRepository;
    private final Clock clock = Clock.systemUTC();

    public TaskEvaluator(TaskStepRepository stepRepository, EvaluationRepository evaluationRepository,
                         BadCaseRepository badCaseRepository) {
        this.stepRepository = stepRepository;
        this.evaluationRepository = evaluationRepository;
        this.badCaseRepository = badCaseRepository;
    }

    public EvaluationResult evaluate(AgentTask task) {
        List<TaskStep> steps = stepRepository.findByTaskId(task.taskId());
        boolean resultNotEmpty = task.result() != null && !task.result().isBlank();
        boolean weatherTask = task.goal().contains("天气") || task.goal().contains("出行");
        boolean requiredToolUsed = !weatherTask || steps.stream()
                .anyMatch(step -> "weather".equals(step.toolName()) && "SUCCEEDED".equals(step.status()));
        boolean containsEvidence = !weatherTask || resultNotEmpty && task.result().contains("天气依据");
        boolean containsAdvice = !task.goal().contains("建议") && !task.goal().contains("出行")
                || resultNotEmpty && task.result().contains("建议");
        boolean withinStepBudget = task.currentStep() <= task.maxSteps();

        List<String> reasons = new ArrayList<>();
        if (task.status() != TaskStatus.SUCCEEDED) reasons.add("RUNTIME_NOT_SUCCEEDED");
        if (!resultNotEmpty) reasons.add("EMPTY_RESULT");
        if (!requiredToolUsed) reasons.add("WRONG_OR_MISSING_TOOL");
        if (!containsEvidence) reasons.add("MISSING_EVIDENCE");
        if (!containsAdvice) reasons.add("MISSING_ADVICE");
        if (!withinStepBudget) reasons.add("STEP_BUDGET_EXCEEDED");

        EvaluationResult result = new EvaluationResult(UUID.randomUUID().toString(), task.taskId(),
                reasons.isEmpty(), resultNotEmpty, requiredToolUsed, containsEvidence, containsAdvice,
                withinStepBudget, List.copyOf(reasons), clock.instant());
        evaluationRepository.insert(result);

        if (!result.passed()) {
            badCaseRepository.insert(new BadCase(UUID.randomUUID().toString(), task.taskId(),
                    category(reasons), String.join(",", reasons), trace(steps),
                    task.promptVersion(), task.modelName(), clock.instant()));
        }
        return result;
    }

    private BadCaseCategory category(List<String> reasons) {
        if (reasons.size() > 1) return BadCaseCategory.MULTIPLE_QUALITY_FAILURES;
        return switch (reasons.get(0)) {
            case "RUNTIME_NOT_SUCCEEDED" -> BadCaseCategory.RUNTIME_ERROR;
            case "EMPTY_RESULT" -> BadCaseCategory.EMPTY_RESULT;
            case "WRONG_OR_MISSING_TOOL" -> BadCaseCategory.WRONG_TOOL;
            case "MISSING_EVIDENCE" -> BadCaseCategory.MISSING_EVIDENCE;
            case "MISSING_ADVICE" -> BadCaseCategory.MISSING_ADVICE;
            default -> BadCaseCategory.STEP_BUDGET_EXCEEDED;
        };
    }

    private String trace(List<TaskStep> steps) {
        return steps.stream()
                .map(step -> step.sequence() + ":" + step.toolName() + ":" + step.status())
                .reduce((left, right) -> left + " -> " + right)
                .orElse("NO_STEPS");
    }
}
