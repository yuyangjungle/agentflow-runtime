package com.agentflow.runtime.execution;

public record ToolObservation(String toolName, String input, String output) {

    public ToolObservation {
        if (toolName == null || toolName.isBlank()) throw new IllegalArgumentException("toolName is required");
        if (input == null || input.isBlank()) throw new IllegalArgumentException("input is required");
        if (output == null || output.isBlank()) throw new IllegalArgumentException("output is required");
    }
}
