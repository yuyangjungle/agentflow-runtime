# Interview Guide

## Two-minute introduction

AgentFlow Runtime is a minimal platform for durable and observable Agent tasks. The API atomically persists an idempotent task and its transactional-outbox event. A Relay sends at-least-once wake-ups; a Worker uses an atomic conditional claim so duplicate deliveries do not duplicate execution. The Worker executes one controlled model-tool step, persists the trace, enforces a wall-clock deadline and bounded retries, and evaluates terminal results. Failed quality checks are stored as Bad Cases. An interrupted single-node process requeues in-flight tasks on restart.

The current implementation is intentionally single-node: H2 and the local queue make the demo deterministic. Interfaces isolate model, queue, tools, and Prompt registry so the production path can replace them with Qwen/AgentScope, RocketMQ, Nacos, Higress, and Kubernetes without rewriting the task domain.

## Request flow

1. `POST /api/v1/tasks` validates the request.
2. `requestId` enforces idempotency.
3. The task is persisted as `QUEUED`.
4. A Relay reads due Outbox events and writes task IDs to a bounded wake-up queue.
5. Worker atomically changes only a `QUEUED` task to `RUNNING` and acknowledges its Outbox events in the same short transaction.
6. Model selects a tool and generates the final answer.
7. Every attempt is stored in `task_step`.
8. Temporary errors are retried within budget.
9. Terminal tasks are evaluated.
10. Failed evaluations become Bad Cases.

## High-value questions

### Why not call the model synchronously in the API?

Agent tasks may be slow, retried, cancelled, or resumed. Separating API admission from Worker execution avoids holding HTTP connections and allows independent scaling and recovery.

### Is the queue reliable?

The in-memory queue is not durable and does not need to be: it is only a wake-up hint. H2 Outbox is the local source of truth. Unacknowledged `DISPATCHED` events have a lease and become due again; a full queue records the failure and retries with backoff. Production replaces the wake-up transport with RocketMQ and H2 with a shared database while retaining the Outbox contract.

### Can the current application scale to multiple replicas?

Not as a validated production deployment. Atomic claim tolerates duplicate deliveries and worker ownership leases fence stale in-flight writers, but H2 is local and the wake-up queue remains process-local. The Kubernetes sample deliberately uses one replica. Horizontal scaling still requires a shared database, RocketMQ or Kafka for cross-instance wake-ups, and end-to-end failover tests under multiple Worker replicas.

### Why keep MockModel after adding Qwen?

Mock mode provides deterministic regression tests and an offline interview demo. Qwen mode proves the external model adapter but should not make core runtime tests depend on network or model variability.

### Is this ReAct?

The current loop has the same controlled action-observation shape but is deliberately limited to one tool decision. AgentScope integration is the next extension for a richer ReAct loop. Do not claim that the current custom loop implements the full AgentScope runtime.

### What does the feedback loop prove?

The same task with Prompt v1 completes technically but fails quality rules. Prompt v2 adds evidence and advice requirements and passes. Task trace, Prompt version, evaluation, and Bad Case are linked, making the improvement reproducible.

### What consistency guarantee does v0.2 provide?

Task creation and event creation are atomic because both rows are written in one transaction. Relay delivery is at least once, so duplicates are expected. Atomic claim makes entry to one task attempt effectively once. This is not a blanket “exactly once” claim: external tools need their own idempotency keys, and multi-replica crash recovery needs distributed leases.

### Where would Nacos fit?

`PromptRegistry` is the control-plane abstraction. `LocalPromptRegistry` is the MVP implementation; Nacos can provide centralized versions, dynamic updates, environment isolation, gray release, and rollback.

### Where would Higress fit?

Higress/MSE AI Gateway sits between the runtime and model providers for authentication, rate limiting, routing, fallback, token accounting, and observability.

### Which metrics matter?

System metrics include queue depth, task latency, error rate, and retry rate. Agent metrics include step count and tool success. Quality metrics include evaluation pass rate, Bad Case category, and Prompt-version comparison.
