package com.agentflow.runtime.execution;

public record AgentDecision(Type type, String toolName, String toolInput, String answer) {

    public enum Type { TOOL, FINAL }

    public AgentDecision {
        if (type == null) {
            throw new IllegalArgumentException("Decision type is required");
        }
        if (type == Type.TOOL) {
            requireText(toolName, "toolName");
            requireText(toolInput, "toolInput");
            if (answer != null) throw new IllegalArgumentException("Tool decision cannot contain an answer");
        } else {
            requireText(answer, "answer");
            if (toolName != null || toolInput != null) {
                throw new IllegalArgumentException("Final decision cannot contain a tool");
            }
        }
    }

    public static AgentDecision tool(String toolName, String toolInput) {
        return new AgentDecision(Type.TOOL, toolName, toolInput, null);
    }

    public static AgentDecision finalAnswer(String answer) {
        return new AgentDecision(Type.FINAL, null, null, answer);
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
