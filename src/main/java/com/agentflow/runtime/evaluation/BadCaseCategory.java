package com.agentflow.runtime.evaluation;

public enum BadCaseCategory {
    RUNTIME_ERROR,
    EMPTY_RESULT,
    WRONG_TOOL,
    MISSING_EVIDENCE,
    MISSING_ADVICE,
    STEP_BUDGET_EXCEEDED,
    MULTIPLE_QUALITY_FAILURES
}
