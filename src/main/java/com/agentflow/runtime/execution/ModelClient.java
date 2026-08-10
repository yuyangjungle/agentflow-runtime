package com.agentflow.runtime.execution;

public interface ModelClient {
    String name();
    String chooseTool(String goal);
    String generateAnswer(String goal, String toolName, String toolOutput, String promptVersion);
}
