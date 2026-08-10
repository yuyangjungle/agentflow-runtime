package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.task.domain.FailureMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTaskRequest(
        @NotBlank @Size(max = 128) String requestId,
        @NotBlank @Size(max = 128) String userId,
        @NotBlank @Size(max = 4000) String goal,
        @Min(1) @Max(8) Integer maxSteps,
        @Min(1) @Max(300) Integer timeoutSeconds,
        FailureMode failureMode,
        @Size(max = 128) String promptVersion) {
}
