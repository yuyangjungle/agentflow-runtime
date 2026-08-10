package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;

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
