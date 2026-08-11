package com.agentflow.runtime.execution;

public record ModelUsage(int promptTokens, int completionTokens, int totalTokens) {

    public ModelUsage {
        if (promptTokens < 0 || completionTokens < 0 || totalTokens < 0) {
            throw new IllegalArgumentException("Token usage cannot be negative");
        }
        if (totalTokens < promptTokens + completionTokens) {
            throw new IllegalArgumentException("Total tokens cannot be less than prompt plus completion tokens");
        }
    }

    public static ModelUsage unknown() {
        return new ModelUsage(0, 0, 0);
    }
}
