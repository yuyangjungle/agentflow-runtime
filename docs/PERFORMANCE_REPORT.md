# Performance and observability report

## Result

Under the same local Docker constraints, median completion throughput increased from **8.24 to 28.27 tasks/s (3.43x)**. Median-run P95 end-to-end latency fell from **21.45 s to 4.80 s (77.6%)**, while P50 fell from **12.65 s to 3.80 s (70.0%)**.

| Metric (median of 3 runs) | Before | After | Change |
|---|---:|---:|---:|
| Completion throughput | 8.24 tasks/s | 28.27 tasks/s | 3.43x |
| End-to-end P50 | 12,648.78 ms | 3,800.31 ms | -70.0% |
| End-to-end P95 | 21,451.53 ms | 4,800.27 ms | -77.6% |
| Representative Outbox attempts / 200 tasks | 533 | 200 | 2.67x amplification removed |

Raw samples are checked in as [`performance/baseline.json`](performance/baseline.json) and [`performance/after.json`](performance/after.json).

## What was slow

The original scheduled worker removed and executed one task synchronously every 100 ms. The HTTP admission path was already asynchronous and comparatively fast, so queued work accumulated behind a serial consumer. A five-second Outbox acknowledgement lease could expire while a task waited in the local queue, producing safe but unnecessary redelivery.

The evidence matched that hypothesis:

- admission throughput was roughly 100 requests/s;
- completion throughput was only about 8 tasks/s;
- 200 completed tasks generated 533 dispatch attempts;
- P95 latency grew to more than 20 seconds as the queue drained serially.

## Change

The scheduler now drains a bounded batch into a fixed, bounded worker pool:

- four worker threads execute tasks concurrently;
- a 128-item local executor queue applies explicit backpressure;
- the scheduler drains at most 32 queue entries per tick;
- rejected submissions are counted and left for the Outbox lease to redeliver;
- the atomic database claim remains the source of execution idempotency.

This improves throughput without weakening the Transactional Outbox or at-least-once delivery contract. It is intentionally a bounded pool rather than an unbounded thread-per-task design.

## Prometheus signals

`GET /actuator/prometheus` now exposes:

- `agentflow_tasks_accepted_total`
- `agentflow_tasks_claims_total{result=...}`
- `agentflow_tasks_completion_seconds`
- `agentflow_tasks_retries_total`
- `agentflow_tasks_recovered_total`
- `agentflow_outbox_relay_attempts_total`
- `agentflow_outbox_relay_redeliveries_total`
- `agentflow_outbox_relay_failures_total`
- `agentflow_queue_depth`
- `agentflow_worker_active`
- `agentflow_worker_queue_depth`
- `agentflow_worker_submissions_total{result="rejected"}`
- `agentflow_agent_decisions_total{type="tool|final"}`
- `agentflow_agent_tool_calls_total{tool=...,outcome="succeeded"}`
- `agentflow_agent_step_budget_exhaustions_total`

Useful alert candidates are sustained worker rejection, a growing local queue, Outbox redelivery, relay failure, and a rising completion-latency histogram.

## Reproduce

Build and start the application, then run the dependency-free Java load driver:

```powershell
mvn clean verify
docker build -t agentflow-runtime:perf .
docker run --rm --name agentflow-perf --cpus 1.0 --memory 768m `
  -p 18083:8080 `
  -e SPRING_PROFILES_ACTIVE=prod `
  -e AGENTFLOW_MODEL_PROVIDER=mock `
  -e AGENTFLOW_WRITE_TOKEN=perf-token `
  -v agentflow-perf-data:/data `
  agentflow-runtime:perf
```

In another terminal:

```powershell
java scripts/LoadTest.java http://localhost:18083 perf-token 200 20 120
Invoke-WebRequest -UseBasicParsing http://localhost:18083/actuator/prometheus
```

Use a fresh data volume for each comparable run. The driver reports API admission latency separately from task end-to-end latency.

## Honest boundary

This is a small, local comparison, not a production capacity claim. It uses one application instance, one CPU, persistent H2, a Mock model, local tools, and a client on the same machine. It does not measure real LLM latency, multi-instance contention, RocketMQ, MySQL, Kubernetes networking, or long-duration stability. The three-run median reduces one-run noise but is not a substitute for a controlled benchmark platform.

The result demonstrates a disciplined workflow: establish a baseline, identify a queueing bottleneck, change one architectural dimension, retain reliability invariants, expose operational signals, and rerun the same workload.
