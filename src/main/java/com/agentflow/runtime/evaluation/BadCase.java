package com.agentflow.runtime.evaluation;

import java.time.Instant;

public record BadCase(
        String badCaseId,
        String taskId,
        BadCaseCategory category,
        String reason,
        String traceSnapshot,
        String promptVersion,
        String modelName,
        Instant createdAt) {
}
