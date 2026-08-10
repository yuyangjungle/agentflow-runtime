package com.agentflow.runtime.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class OutboxObservabilityIntegrationTest {

    @Autowired private WebTestClient client;

    @Test
    void exposesReadOnlyDispatchBacklogAndAttemptMetrics() {
        client.get().uri("/api/v1/runtime/outbox")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.pendingEvents").isNumber()
                .jsonPath("$.dispatchedEvents").isNumber()
                .jsonPath("$.consumedEvents").isNumber()
                .jsonPath("$.failedEvents").isNumber()
                .jsonPath("$.totalDispatchAttempts").isNumber()
                .jsonPath("$.oldestOutstandingAgeMs").isNumber()
                .jsonPath("$.observedAt").exists();
    }
}
