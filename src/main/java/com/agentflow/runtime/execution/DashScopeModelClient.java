package com.agentflow.runtime.execution;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "agentflow.model.provider", havingValue = "qwen")
public class DashScopeModelClient implements ModelClient {

    private final WebClient webClient;
    private final String model;

    public DashScopeModelClient(
            WebClient.Builder builder,
            @Value("${agentflow.model.base-url}") String baseUrl,
            @Value("${agentflow.model.api-key}") String apiKey,
            @Value("${agentflow.model.name:qwen-plus}") String model) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("DASHSCOPE_API_KEY is required when provider=qwen");
        }
        this.webClient = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
        this.model = model;
    }

    @Override
    public String name() { return model; }

    @Override
    public String chooseTool(String goal) {
        return goal.contains("天气") || goal.contains("出行") ? "weather" : "calculator";
    }

    @Override
    public String generateAnswer(String goal, String toolName, String toolOutput, String promptVersion,
                                 Duration timeout) {
        Map<String, Object> request = Map.of(
                "model", model,
                "temperature", 0.1,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt(promptVersion)),
                        Map.of("role", "user", "content",
                                "用户目标：" + goal + "\n工具：" + toolName + "\n工具结果：" + toolOutput)));
        ChatResponse response = webClient.post()
                .uri("/chat/completions")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(ChatResponse.class)
                .block(timeout);
        if (response == null || response.choices() == null || response.choices().isEmpty()
                || response.choices().get(0).message() == null) {
            throw new IllegalStateException("Qwen returned an empty response");
        }
        return response.choices().get(0).message().content();
    }

    private String systemPrompt(String promptVersion) {
        if (promptVersion.endsWith("1.0.0")) return "使用工具结果简洁回答用户问题。";
        return "必须基于工具结果回答，明确写出天气依据，并给出可执行的出行建议。";
    }

    public record ChatResponse(List<Choice> choices) {}
    public record Choice(Message message) {}
    public record Message(String role, String content) {}
}
