package com.agentflow.runtime.task.domain;

public enum FailureMode {
    NONE,
    WEATHER_TOOL_FAIL_ONCE,
    MODEL_TIMEOUT_ONCE,
    PERMANENT_TOOL_FAILURE,
    UNEXPECTED_WORKER_FAILURE
}
