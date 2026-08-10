package com.agentflow.runtime.evaluation;

import java.time.Instant;
import java.util.List;

public record EvaluationResult(
        String evaluationId,
        String taskId,
        boolean passed,
        boolean resultNotEmpty,
        boolean requiredToolUsed,
        boolean containsEvidence,
        boolean containsAdvice,
        boolean withinStepBudget,
        List<String> failureReasons,
        Instant createdAt) {
}
