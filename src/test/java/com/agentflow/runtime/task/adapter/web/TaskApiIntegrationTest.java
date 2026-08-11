package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.evaluation.BadCase;
import com.agentflow.runtime.evaluation.EvaluationResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class TaskApiIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void createsPersistsAndReadsTask() {
        Map<String, Object> request = Map.of(
                "requestId", "integration-001",
                "userId", "candidate",
                "goal", "查询杭州天气并给出出行建议",
                "maxSteps", 4,
                "timeoutSeconds", 60);

        TaskResponse created = client.post().uri("/api/v1/tasks")
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TaskResponse.class)
                .returnResult().getResponseBody();

        assertThat(created).isNotNull();
        TaskResponse completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));
        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.result()).contains("天气依据").contains("出行建议");

        client.get().uri("/api/v1/tasks/{taskId}", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.requestId").isEqualTo("integration-001")
                .jsonPath("$.status").isEqualTo("SUCCEEDED");

        client.get().uri("/api/v1/tasks/{taskId}/steps", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].toolName").isEqualTo("weather")
                .jsonPath("$[0].status").isEqualTo("SUCCEEDED");

        client.get().uri("/api/v1/tasks/{taskId}/model-calls", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].modelName").isEqualTo("mock-model")
                .jsonPath("$[0].outcome").isEqualTo("SUCCEEDED")
                .jsonPath("$[0].decisionType").isEqualTo("TOOL")
                .jsonPath("$[1].decisionType").isEqualTo("FINAL")
                .jsonPath("$[1].totalTokens").isEqualTo(0);

        client.get().uri("/api/v1/tasks/{taskId}/evaluation", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.passed").isEqualTo(true)
                .jsonPath("$.requiredToolUsed").isEqualTo(true)
                .jsonPath("$.containsEvidence").isEqualTo(true)
                .jsonPath("$.containsAdvice").isEqualTo(true);
    }

    @Test
    void repeatedRequestIdReturnsSameTask() {
        Map<String, Object> request = Map.of(
                "requestId", "idempotent-001",
                "userId", "candidate",
                "goal", "计算 17 * 23");

        TaskResponse first = create(request);
        TaskResponse second = create(request);

        assertThat(second.taskId()).isEqualTo(first.taskId());
    }

    @Test
    void executesACompoundGoalAsAReActStyleMultiToolLoop() {
        TaskResponse created = create(Map.of(
                "requestId", "multi-tool-001",
                "userId", "candidate",
                "goal", "查询杭州天气并计算 17 * 23，再给出出行建议",
                "maxSteps", 4));

        TaskResponse completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));
        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.currentStep()).isEqualTo(2);
        assertThat(completed.result()).contains("天气依据").contains("计算结果：391").contains("出行建议");

        client.get().uri("/api/v1/tasks/{taskId}/steps", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].toolName").isEqualTo("weather")
                .jsonPath("$[1].toolName").isEqualTo("calculator");
    }

    @Test
    void concurrentRequestsReturnTheSameTask() {
        Map<String, Object> request = Map.of(
                "requestId", "concurrent-idempotent-001",
                "userId", "candidate",
                "goal", "calculate 17 * 23");
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<CompletableFuture<TaskResponse>> futures = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(ignored -> CompletableFuture.supplyAsync(() -> create(request), executor))
                    .toList();
            List<String> taskIds = futures.stream()
                    .map(CompletableFuture::join)
                    .map(TaskResponse::taskId)
                    .distinct()
                    .toList();

            assertThat(taskIds).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsInvalidStepBudget() {
        client.post().uri("/api/v1/tasks")
                .bodyValue(Map.of("requestId", "invalid-001", "userId", "candidate",
                        "goal", "test", "maxSteps", 99))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("VALIDATION_ERROR");
    }

    @Test
    void returnsStructuredNotFoundError() {
        client.get().uri("/api/v1/tasks/not-exist")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.code").isEqualTo("TASK_NOT_FOUND");
    }

    @Test
    void retriesOneTemporaryFailureAndThenSucceeds() {
        TaskResponse created = create(Map.of(
                "requestId", "retry-once-001",
                "userId", "candidate",
                "goal", "查询杭州天气并给出出行建议",
                "failureMode", "WEATHER_TOOL_FAIL_ONCE"));

        TaskResponse completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));
        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.retryCount()).isEqualTo(1);

        client.get().uri("/api/v1/tasks/{taskId}/steps", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].status").isEqualTo("FAILED")
                .jsonPath("$[1].status").isEqualTo("SUCCEEDED");
    }

    @Test
    void exhaustsRetryBudgetAndFails() {
        TaskResponse created = create(Map.of(
                "requestId", "permanent-failure-001",
                "userId", "candidate",
                "goal", "查询杭州天气",
                "failureMode", "PERMANENT_TOOL_FAILURE"));

        TaskResponse completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));
        assertThat(completed.status().name()).isEqualTo("FAILED");
        assertThat(completed.retryCount()).isEqualTo(2);
        assertThat(completed.errorCode()).isEqualTo("TOOL_UNAVAILABLE");

        client.get().uri("/api/v1/tasks/{taskId}/evaluation", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.passed").isEqualTo(false)
                .jsonPath("$.failureReasons[0]").isEqualTo("RUNTIME_NOT_SUCCEEDED");

        java.util.List<BadCase> badCases = client.get().uri("/api/v1/bad-cases")
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(BadCase.class)
                .returnResult().getResponseBody();
        assertThat(badCases).isNotNull();
        assertThat(badCases).anyMatch(badCase -> badCase.taskId().equals(created.taskId()));
    }

    @Test
    void unexpectedWorkerFailureBecomesAnObservableTerminalFailure() {
        TaskResponse created = create(Map.of(
                "requestId", "unexpected-worker-failure-001",
                "userId", "candidate",
                "goal", "calculate 17 * 23",
                "failureMode", "UNEXPECTED_WORKER_FAILURE"));

        TaskResponse completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));
        assertThat(completed.status().name()).isEqualTo("FAILED");
        assertThat(completed.errorCode()).isEqualTo("UNEXPECTED_WORKER_ERROR");

        client.get().uri("/api/v1/tasks/{taskId}/steps", created.taskId())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].actionType").isEqualTo("SYSTEM")
                .jsonPath("$[0].status").isEqualTo("FAILED");
    }

    @Test
    void newerPromptVersionFixesTheQualityFailure() {
        Map<String, Object> base = Map.of(
                "userId", "candidate",
                "goal", "查询杭州天气并给出出行建议");
        java.util.Map<String, Object> v1Request = new java.util.HashMap<>(base);
        v1Request.put("requestId", "prompt-v1-001");
        v1Request.put("promptVersion", "travel-agent:1.0.0");
        java.util.Map<String, Object> v2Request = new java.util.HashMap<>(base);
        v2Request.put("requestId", "prompt-v2-001");
        v2Request.put("promptVersion", "travel-agent:1.1.0");

        TaskResponse v1 = awaitTerminal(create(v1Request).taskId(), Duration.ofSeconds(5));
        TaskResponse v2 = awaitTerminal(create(v2Request).taskId(), Duration.ofSeconds(5));

        assertThat(v1.status().name()).isEqualTo("SUCCEEDED");
        assertThat(v2.status().name()).isEqualTo("SUCCEEDED");
        assertThat(v1.promptVersion()).isEqualTo("travel-agent:1.0.0");
        assertThat(v2.promptVersion()).isEqualTo("travel-agent:1.1.0");

        boolean v1Passed = evaluationPassed(v1.taskId());
        boolean v2Passed = evaluationPassed(v2.taskId());
        assertThat(v1Passed).isFalse();
        assertThat(v2Passed).isTrue();
    }

    private TaskResponse create(Map<String, Object> request) {
        return client.post().uri("/api/v1/tasks")
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TaskResponse.class)
                .returnResult().getResponseBody();
    }

    private TaskResponse awaitTerminal(String taskId, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        TaskResponse latest = null;
        while (System.nanoTime() < deadline) {
            latest = client.get().uri("/api/v1/tasks/{taskId}", taskId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody(TaskResponse.class)
                    .returnResult().getResponseBody();
            if (latest != null && latest.status().isTerminal()) {
                return latest;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting task", exception);
            }
        }
        throw new AssertionError("Task did not reach terminal state. Latest=" + latest);
    }

    private boolean evaluationPassed(String taskId) {
        EvaluationResult result = client.get().uri("/api/v1/tasks/{taskId}/evaluation", taskId)
                .exchange()
                .expectStatus().isOk()
                .expectBody(EvaluationResult.class)
                .returnResult().getResponseBody();
        return result != null && result.passed();
    }
}
