package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;
import java.util.List;

@Component
@ConditionalOnProperty(name = "agentflow.model.provider", havingValue = "mock", matchIfMissing = true)
public class MockModelClient implements ModelClient {

    private final long delayMs;

    public MockModelClient(@Value("${agentflow.model.mock-delay-ms:0}") long delayMs) {
        this.delayMs = delayMs;
    }

    @Override
    public String name() { return "mock-model"; }

    @Override
    public String chooseTool(String goal) {
        return goal.contains("天气") || goal.contains("出行") ? "weather" : "calculator";
    }

    @Override
    public String generateAnswer(String goal, String toolName, String toolOutput, String promptVersion,
                                 Duration timeout) {
        pauseForFailureInjection();
        if ("weather".equals(toolName)) {
            if (promptVersion.endsWith("1.0.0")) {
                return "查询完成：" + toolOutput + "。";
            }
            return "天气依据：" + toolOutput + "。出行建议：携带雨具，穿轻便防水外套，并预留通勤时间。";
        }
        return "根据计算器工具结果，答案是 " + toolOutput + "。";
    }

    @Override
    public AgentDecision decide(String goal, List<ToolObservation> observations,
                                String promptVersion, Duration timeout) {
        boolean needsWeather = goal.contains("天气") || goal.contains("出行");
        boolean needsCalculator = goal.contains("计算") || goal.matches(".*\\d+\\s*[+*x×-]\\s*\\d+.*");
        boolean usedWeather = observations.stream().anyMatch(item -> "weather".equals(item.toolName()));
        boolean usedCalculator = observations.stream().anyMatch(item -> "calculator".equals(item.toolName()));

        if (needsWeather && !usedWeather) return AgentDecision.tool("weather", goal);
        if (needsCalculator && !usedCalculator) return AgentDecision.tool("calculator", goal);
        if (observations.isEmpty()) return AgentDecision.tool(chooseTool(goal), goal);

        String weather = observations.stream().filter(item -> "weather".equals(item.toolName()))
                .map(ToolObservation::output).findFirst().orElse(null);
        String calculation = observations.stream().filter(item -> "calculator".equals(item.toolName()))
                .map(ToolObservation::output).findFirst().orElse(null);
        if (weather != null && calculation != null) {
            pauseForFailureInjection();
            return AgentDecision.finalAnswer("天气依据：" + weather + "。计算结果：" + calculation
                    + "。出行建议：携带雨具，穿轻便防水外套，并预留通勤时间。");
        }
        ToolObservation latest = observations.get(observations.size() - 1);
        return AgentDecision.finalAnswer(generateAnswer(goal, latest.toolName(), latest.output(),
                promptVersion, timeout));
    }

    private void pauseForFailureInjection() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Mock model delay was interrupted", exception);
        }
    }
}
