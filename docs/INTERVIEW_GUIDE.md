# Interview Guide

## Two-minute introduction

AgentFlow Runtime is a minimal platform for durable and observable Agent tasks. The API first enforces request idempotency, persists the task, and publishes it to a bounded queue after commit. A Worker executes one controlled model-tool step, persists the trace, enforces a task deadline and bounded retries, and evaluates terminal results. Failed quality checks are stored as Bad Cases with model, Prompt version, and trace metadata. The same case can be replayed against Prompt v1 and v2 to demonstrate a measurable feedback loop.

The current implementation is intentionally single-node: H2 and the local queue make the demo deterministic. Interfaces isolate model, queue, tools, and Prompt registry so the production path can replace them with Qwen/AgentScope, RocketMQ, Nacos, Higress, and Kubernetes without rewriting the task domain.

## Request flow

1. `POST /api/v1/tasks` validates the request.
2. `requestId` enforces idempotency.
3. The task is persisted as `QUEUED`.
4. After the database transaction commits, the task ID enters a bounded queue.
5. Worker claims the task in a short transaction, then runs model/tool I/O outside database transactions.
6. Model selects a tool and generates the final answer.
7. Every attempt is stored in `task_step`.
8. Temporary errors are retried within budget.
9. Terminal tasks are evaluated.
10. Failed evaluations become Bad Cases.

## High-value questions

### Why not call the model synchronously in the API?

Agent tasks may be slow, retried, cancelled, or resumed. Separating API admission from Worker execution avoids holding HTTP connections and allows independent scaling and recovery.

### Is the queue reliable?

The current queue is process-local and intentionally not described as reliable. Production evolution replaces it with RocketMQ and uses an outbox or transactional event pattern to close the database/queue dual-write gap.

### Can the current application scale to multiple replicas?

No. H2 and the local queue are local to each process. The Kubernetes sample deliberately uses one replica. Horizontal scaling requires an external database, RocketMQ, distributed idempotency, and optimistic locking.

### Why keep MockModel after adding Qwen?

Mock mode provides deterministic regression tests and an offline interview demo. Qwen mode proves the external model adapter but should not make core runtime tests depend on network or model variability.

### Is this ReAct?

The current loop has the same controlled action-observation shape but is deliberately limited to one tool decision. AgentScope integration is the next extension for a richer ReAct loop. Do not claim that the current custom loop implements the full AgentScope runtime.

### What does the feedback loop prove?

The same task with Prompt v1 completes technically but fails quality rules. Prompt v2 adds evidence and advice requirements and passes. Task trace, Prompt version, evaluation, and Bad Case are linked, making the improvement reproducible.

### What is the biggest consistency risk?

The local handoff now publishes only after the database commit, so a Worker cannot observe an uncommitted task. It is still not atomic: a crash or full queue after commit may leave a queued task that was never published. Production design uses an outbox table and a relay, or a transactional message mechanism.

### Where would Nacos fit?

`PromptRegistry` is the control-plane abstraction. `LocalPromptRegistry` is the MVP implementation; Nacos can provide centralized versions, dynamic updates, environment isolation, gray release, and rollback.

### Where would Higress fit?

Higress/MSE AI Gateway sits between the runtime and model providers for authentication, rate limiting, routing, fallback, token accounting, and observability.

### Which metrics matter?

System metrics include queue depth, task latency, error rate, and retry rate. Agent metrics include step count and tool success. Quality metrics include evaluation pass rate, Bad Case category, and Prompt-version comparison.
