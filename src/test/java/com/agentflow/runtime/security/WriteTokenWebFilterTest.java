package com.agentflow.runtime.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class WriteTokenWebFilterTest {

    @Test
    void rejectsWriteWithoutConfiguredToken() {
        WriteTokenWebFilter filter = new WriteTokenWebFilter("secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/tasks").build());

        filter.filter(exchange, ignored -> Mono.error(new AssertionError("chain must not run"))).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void acceptsWriteWithMatchingToken() {
        WriteTokenWebFilter filter = new WriteTokenWebFilter("secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/tasks")
                        .header(WriteTokenWebFilter.HEADER, "secret").build());
        AtomicBoolean invoked = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            invoked.set(true);
            return Mono.empty();
        }).block();

        assertThat(invoked).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void keepsReadEndpointsPublic() {
        WriteTokenWebFilter filter = new WriteTokenWebFilter("secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/prompts").build());
        AtomicBoolean invoked = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            invoked.set(true);
            return Mono.empty();
        }).block();

        assertThat(invoked).isTrue();
    }
}
