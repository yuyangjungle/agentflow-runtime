package com.agentflow.runtime.execution;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    private final ObjectMapper objectMapper;
    private final String model;

    public DashScopeModelClient(
            WebClient.Builder builder,
            ObjectMapper objectMapper,
            @Value("${agentflow.model.base-url}") String baseUrl,
            @Value("${agentflow.model.api-key}") String apiKey,
            @Value("${agentflow.model.name:qwen-plus}") String model) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("DASHSCOPE_API_KEY is required when provider=qwen");
        }
        this.webClient = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
        this.objectMapper = objectMapper;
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
        return requiredContent(response);
    }

    @Override
    public AgentDecision decide(String goal, List<ToolObservation> observations,
                                String promptVersion, Duration timeout) {
        Map<String, Object> request = Map.of(
                "model", model,
                "temperature", 0.1,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", decisionPrompt(promptVersion)),
                        Map.of("role", "user", "content", decisionInput(goal, observations))));
        ChatResponse response = webClient.post()
                .uri("/chat/completions")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(ChatResponse.class)
                .block(timeout);
        String content = requiredContent(response);
        try {
            JsonNode decision = objectMapper.readTree(content);
            String type = requiredText(decision, "type");
            return switch (type) {
                case "tool" -> toolDecision(decision);
                case "final" -> AgentDecision.finalAnswer(requiredText(decision, "answer"));
                default -> throw new IllegalStateException("Qwen returned unsupported decision type: " + type);
            };
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Qwen returned invalid decision JSON", exception);
        }
    }

    private String systemPrompt(String promptVersion) {
        if (promptVersion.endsWith("1.0.0")) return "使用工具结果简洁回答用户问题。";
        return "必须基于工具结果回答，明确写出天气依据，并给出可执行的出行建议。";
    }

    private String decisionPrompt(String promptVersion) {
        return systemPrompt(promptVersion) + "\n"
                + "你是 Agent 决策器，可用工具只有 weather 和 calculator。必须输出 JSON："
                + "调用工具时输出 {\"type\":\"tool\",\"toolName\":\"weather|calculator\","
                + "\"toolInput\":\"...\"}；信息足够时输出 {\"type\":\"final\",\"answer\":\"...\"}。"
                + "不要输出思维过程或 JSON 之外的文本。";
    }

    private String decisionInput(String goal, List<ToolObservation> observations) {
        try {
            return "用户目标：" + goal + "\n已获得的工具观察：" + objectMapper.writeValueAsString(observations);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize tool observations", exception);
        }
    }

    private String requiredContent(ChatResponse response) {
        if (response == null || response.choices() == null || response.choices().isEmpty()
                || response.choices().get(0).message() == null
                || response.choices().get(0).message().content() == null
                || response.choices().get(0).message().content().isBlank()) {
            throw new IllegalStateException("Qwen returned an empty response");
        }
        return response.choices().get(0).message().content();
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalStateException("Qwen decision is missing text field: " + field);
        }
        return value.textValue();
    }

    private AgentDecision toolDecision(JsonNode decision) {
        String toolName = requiredText(decision, "toolName");
        if (!List.of("weather", "calculator").contains(toolName)) {
            throw new IllegalStateException("Qwen requested unsupported tool: " + toolName);
        }
        return AgentDecision.tool(toolName, requiredText(decision, "toolInput"));
    }

    public record ChatResponse(List<Choice> choices) {}
    public record Choice(Message message) {}
    public record Message(String role, String content) {}
}
