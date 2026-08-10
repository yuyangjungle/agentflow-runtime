package com.agentflow.runtime.evaluation;

import java.util.Optional;

public interface EvaluationRepository {

    EvaluationResult insert(EvaluationResult result);

    Optional<EvaluationResult> findByTaskId(String taskId);
}
