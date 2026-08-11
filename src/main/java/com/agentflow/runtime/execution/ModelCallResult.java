package com.agentflow.runtime.execution;

public record ModelCallResult(AgentDecision decision, ModelUsage usage) {

    public ModelCallResult {
        if (decision == null) throw new IllegalArgumentException("Decision is required");
        if (usage == null) usage = ModelUsage.unknown();
    }

    public static ModelCallResult withoutUsage(AgentDecision decision) {
        return new ModelCallResult(decision, ModelUsage.unknown());
    }
}
