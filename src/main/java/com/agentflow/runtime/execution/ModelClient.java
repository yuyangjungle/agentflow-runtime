package com.agentflow.runtime.execution;

import java.time.Duration;

public interface ModelClient {
    String name();
    String chooseTool(String goal);
    String generateAnswer(String goal, String toolName, String toolOutput, String promptVersion,
                          Duration timeout);
}
