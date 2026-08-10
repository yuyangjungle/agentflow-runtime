package com.agentflow.runtime.outbox;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/runtime")
public class OutboxController {

    private final OutboxRepository outboxRepository;

    public OutboxController(OutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    @GetMapping("/outbox")
    public Mono<OutboxSnapshot> snapshot() {
        return Mono.fromCallable(() -> outboxRepository.snapshot(Instant.now()))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
