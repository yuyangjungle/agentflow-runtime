package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.execution.TaskQueueFullException;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.reactive.server.WebTestClient;

class GlobalErrorHandlerTest {

    @Test
    void mapsQueueOverloadToServiceUnavailable() {
        WebTestClient client = WebTestClient.bindToController(new OverloadController())
                .controllerAdvice(new GlobalErrorHandler())
                .build();

        client.get().uri("/overload")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectBody()
                .jsonPath("$.code").isEqualTo("TASK_QUEUE_FULL")
                .jsonPath("$.details[0]").isEqualTo("Retry later")
                .jsonPath("$.details[1]").isEqualTo("capacity=1000");
    }

    @RestController
    static class OverloadController {
        @GetMapping("/overload")
        void overload() {
            throw new TaskQueueFullException(1_000);
        }
    }
}
