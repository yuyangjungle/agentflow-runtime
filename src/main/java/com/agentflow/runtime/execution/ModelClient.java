package com.agentflow.runtime.execution;

import java.time.Duration;
import java.util.List;

public interface ModelClient {
    String name();
    String chooseTool(String goal);
    String generateAnswer(String goal, String toolName, String toolOutput, String promptVersion,
                          Duration timeout);

    default AgentDecision decide(String goal, List<ToolObservation> observations,
                                 String promptVersion, Duration timeout) {
        if (observations.isEmpty()) {
            return AgentDecision.tool(chooseTool(goal), goal);
        }
        ToolObservation latest = observations.get(observations.size() - 1);
        return AgentDecision.finalAnswer(generateAnswer(goal, latest.toolName(), latest.output(),
                promptVersion, timeout));
    }

    default ModelCallResult decideWithUsage(String goal, List<ToolObservation> observations,
                                            String promptVersion, Duration timeout) {
        return ModelCallResult.withoutUsage(decide(goal, observations, promptVersion, timeout));
    }
}
