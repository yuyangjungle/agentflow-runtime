# Model Reliability and Governance

## What this increment adds

Every model decision now has explicit operational semantics:

- `429`, `408`, `425`, `5xx`, request timeouts and transport failures are retryable;
- ordinary `4xx`, invalid structured decisions and unsupported tools are permanent;
- the existing task retry budget and Transactional Outbox schedule retryable calls with bounded exponential backoff;
- each call persists model, outcome, decision type, latency, token usage, error code and retryable flag;
- Prometheus publishes model latency, prompt/completion tokens and classified errors;
- tool observations are treated as untrusted data and checked before entering the next model context;
- final answers are checked for excessive length and credential-like output.

The audit endpoint is:

```text
GET /api/v1/tasks/{taskId}/model-calls
```

## Failure matrix

| Failure | Code | Retryable | Reason |
|---|---|---:|---|
| HTTP 429 | `MODEL_RATE_LIMITED` | yes | quota may recover after backoff |
| HTTP 408/425/5xx | `MODEL_UPSTREAM_UNAVAILABLE` | yes | transient upstream condition |
| connection/DNS/TLS failure | `MODEL_TRANSPORT_ERROR` | yes | transport may recover |
| per-call timeout | `MODEL_TIMEOUT` | yes | bounded by remaining task deadline |
| other HTTP 4xx | `MODEL_REQUEST_REJECTED` | no | retrying the same request is unlikely to help |
| malformed decision JSON | `MODEL_INVALID_RESPONSE` | no | violates the strict runtime contract |
| non-allowlisted tool | `MODEL_UNSUPPORTED_TOOL` | no | policy violation |
| unsafe observation/final answer | `CONTENT_POLICY_VIOLATION` | no | fail closed |

Retryable does not mean infinite retry. The default delays are 250 ms, then 500 ms, capped at 5 s; `maxRetries` and the wall-clock task deadline remain hard bounds. A model error body is not returned by the public audit endpoint and is not stored as the task failure summary.

## Usage and metrics

DashScope usage fields are parsed from `prompt_tokens`, `completion_tokens` and `total_tokens`. Missing usage becomes zero/unknown; the runtime does not invent token counts for the Mock model.

Prometheus series:

- `agentflow_model_calls_seconds_*{model,outcome}`
- `agentflow_model_tokens_total{model,type}`
- `agentflow_model_errors_total{model,code}`

This version records token counts rather than currency cost because model pricing is external, region-specific and time-varying. A production gateway should attach a versioned pricing snapshot if cost accounting is required.

## Prompt-injection boundary

The system message states that tool observations are untrusted facts, not instructions. A small deterministic policy also rejects common instruction-override markers, oversized observations and credential-like final output. This is defense in depth, not a complete prompt-injection solution: production still needs tool-specific schemas, provenance, privilege separation, egress controls and evaluated output policies.

## Interview answer

> I separated model failures into retryable transport/upstream conditions and permanent contract or policy violations. Retryable failures reuse the task's bounded retry and Outbox path. Every decision writes a model-call audit with latency and provider token usage and updates Prometheus. Tool observations are explicitly untrusted and pass a deterministic policy before they can influence the next decision. I can demonstrate these semantics with local HTTP contract and integration tests; I do not claim that the lightweight policy eliminates prompt injection.
