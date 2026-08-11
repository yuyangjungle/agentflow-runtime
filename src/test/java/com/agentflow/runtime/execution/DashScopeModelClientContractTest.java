package com.agentflow.runtime.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DashScopeModelClientContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sendsBearerStructuredOutputAndParsesToolThenFinalDecisions() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (StubServer server = new StubServer(exchange -> {
            int call = calls.getAndIncrement();
            String content = call == 0
                    ? "{\"type\":\"tool\",\"toolName\":\"weather\",\"toolInput\":\"杭州\"}"
                    : "{\"type\":\"final\",\"answer\":\"杭州明天有雨\"}";
            respond(exchange, 200, chatResponse(content));
        })) {
            DashScopeModelClient client = client(server.baseUrl(), "test-key");

            ModelCallResult toolCall = client.decideWithUsage("查询杭州天气", List.of(),
                    "travel-agent:1.1.0", Duration.ofSeconds(2));
            AgentDecision answer = client.decide("查询杭州天气",
                    List.of(new ToolObservation("weather", "杭州", "小雨")),
                    "travel-agent:1.1.0", Duration.ofSeconds(2));

            assertThat(toolCall.decision()).isEqualTo(AgentDecision.tool("weather", "杭州"));
            assertThat(toolCall.usage()).isEqualTo(ModelUsage.unknown());
            assertThat(answer).isEqualTo(AgentDecision.finalAnswer("杭州明天有雨"));
            assertThat(server.authorizations).containsExactly("Bearer test-key", "Bearer test-key");
            assertThat(server.paths).containsOnly("/compatible-mode/v1/chat/completions");

            JsonNode firstBody = objectMapper.readTree(server.bodies.get(0));
            assertThat(firstBody.path("model").asText()).isEqualTo("qwen-plus");
            assertThat(firstBody.path("temperature").asDouble()).isEqualTo(0.1);
            assertThat(firstBody.path("response_format").path("type").asText()).isEqualTo("json_object");
            assertThat(firstBody.path("messages").get(0).path("content").asText())
                    .contains("必须输出 JSON").contains("weather").contains("calculator")
                    .contains("不可信数据");
            assertThat(server.bodies.get(1)).contains("小雨");
        }
    }

    @Test
    void rejectsInvalidDecisionJsonAndMissingApiKey() throws Exception {
        try (StubServer server = new StubServer(exchange ->
                respond(exchange, 200, chatResponse("not-json")))) {
            DashScopeModelClient client = client(server.baseUrl(), "test-key");

            assertThatThrownBy(() -> client.decide("test", List.of(),
                    "travel-agent:1.1.0", Duration.ofSeconds(2)))
                    .isInstanceOf(ModelClientException.class)
                    .extracting("code").isEqualTo("MODEL_INVALID_RESPONSE");
        }

        try (StubServer server = new StubServer(exchange -> respond(exchange, 200,
                chatResponse("{\"type\":\"tool\",\"toolName\":\"shell\",\"toolInput\":\"rm\"}")))) {
            DashScopeModelClient client = client(server.baseUrl(), "test-key");

            assertThatThrownBy(() -> client.decide("test", List.of(),
                    "travel-agent:1.1.0", Duration.ofSeconds(2)))
                    .isInstanceOf(ModelClientException.class)
                    .extracting("code").isEqualTo("MODEL_UNSUPPORTED_TOOL");
        }

        assertThatThrownBy(() -> client("http://localhost:1", " "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DASHSCOPE_API_KEY");
    }

    @Test
    void enforcesThePerDecisionTimeout() throws Exception {
        try (StubServer server = new StubServer(exchange -> {
            try {
                Thread.sleep(500);
                respond(exchange, 200, chatResponse("{\"type\":\"final\",\"answer\":\"late\"}"));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        })) {
            DashScopeModelClient client = client(server.baseUrl(), "test-key");

            assertThatThrownBy(() -> client.decide("test", List.of(),
                    "travel-agent:1.1.0", Duration.ofMillis(50)))
                    .isInstanceOf(ModelClientException.class)
                    .satisfies(error -> {
                        ModelClientException exception = (ModelClientException) error;
                        assertThat(exception.code()).isEqualTo("MODEL_TIMEOUT");
                        assertThat(exception.retryable()).isTrue();
                    });
        }
    }

    @Test
    void capturesUsageAndClassifiesRetryableAndPermanentHttpFailures() throws Exception {
        try (StubServer server = new StubServer(exchange -> respond(exchange, 200,
                chatResponseWithUsage("{\"type\":\"final\",\"answer\":\"ok\"}", 12, 4)))) {
            ModelCallResult result = client(server.baseUrl(), "test-key").decideWithUsage(
                    "test", List.of(), "travel-agent:1.1.0", Duration.ofSeconds(2));
            assertThat(result.usage()).isEqualTo(new ModelUsage(12, 4, 16));
        }

        try (StubServer server = new StubServer(exchange ->
                respond(exchange, 429, "rate limited".getBytes(StandardCharsets.UTF_8)))) {
            assertThatThrownBy(() -> client(server.baseUrl(), "test-key").decide(
                    "test", List.of(), "travel-agent:1.1.0", Duration.ofSeconds(2)))
                    .isInstanceOf(ModelClientException.class)
                    .satisfies(error -> {
                        ModelClientException exception = (ModelClientException) error;
                        assertThat(exception.code()).isEqualTo("MODEL_RATE_LIMITED");
                        assertThat(exception.retryable()).isTrue();
                        assertThat(exception.httpStatus()).isEqualTo(429);
                    });
        }

        try (StubServer server = new StubServer(exchange ->
                respond(exchange, 400, "bad request".getBytes(StandardCharsets.UTF_8)))) {
            assertThatThrownBy(() -> client(server.baseUrl(), "test-key").decide(
                    "test", List.of(), "travel-agent:1.1.0", Duration.ofSeconds(2)))
                    .isInstanceOf(ModelClientException.class)
                    .satisfies(error -> {
                        ModelClientException exception = (ModelClientException) error;
                        assertThat(exception.code()).isEqualTo("MODEL_REQUEST_REJECTED");
                        assertThat(exception.retryable()).isFalse();
                    });
        }
    }

    private DashScopeModelClient client(String baseUrl, String apiKey) {
        return new DashScopeModelClient(WebClient.builder(), objectMapper, baseUrl, apiKey, "qwen-plus");
    }

    private byte[] chatResponse(String content) throws IOException {
        return objectMapper.writeValueAsBytes(Map.of(
                "choices", List.of(Map.of("message", Map.of("role", "assistant", "content", content)))));
    }

    private byte[] chatResponseWithUsage(String content, int promptTokens,
                                         int completionTokens) throws IOException {
        return objectMapper.writeValueAsBytes(Map.of(
                "choices", List.of(Map.of("message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", promptTokens,
                        "completion_tokens", completionTokens,
                        "total_tokens", promptTokens + completionTokens)));
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private static final class StubServer implements AutoCloseable {
        private final HttpServer server;
        private final List<String> authorizations = new CopyOnWriteArrayList<>();
        private final List<String> paths = new CopyOnWriteArrayList<>();
        private final List<String> bodies = new CopyOnWriteArrayList<>();

        private StubServer(Handler handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/compatible-mode/v1/chat/completions", exchange -> {
                authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                paths.add(exchange.getRequestURI().getPath());
                bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                handler.handle(exchange);
            });
            server.start();
        }

        private String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/compatible-mode/v1";
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
