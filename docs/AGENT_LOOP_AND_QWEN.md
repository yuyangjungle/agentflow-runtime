# Bounded Agent loop and Qwen contract

## What is implemented

The runtime now executes a bounded plan-act-observe loop rather than a fixed single tool call:

```text
claim task
  -> restore successful tool observations
  -> model decision: TOOL or FINAL
       TOOL  -> allowlisted tool -> persist observation -> decide again
       FINAL -> persist result -> evaluate
  -> stop if deadline, retry budget, or maxSteps is exhausted
```

`maxSteps` counts tool invocations. A task can make at most `maxSteps + 1` model decisions because the final decision does not consume a tool slot. If the model requests another tool after the budget is exhausted, the task ends as `FAILED / STEP_BUDGET_EXCEEDED` rather than looping forever.

Each successful tool call is persisted as a `TaskStep`. When a task is retried or recovered after process interruption, the Worker rebuilds the observation list from those successful steps before asking the model what to do next. External model and tool calls remain outside database transactions.

This is accurately described as a **bounded ReAct-style action/observation loop**. The runtime does not store private chain-of-thought, does not implement self-reflection or multi-agent coordination, and does not claim autonomous open-ended planning.

## Deterministic demo

The Mock model supports a compound goal without any external key:

```json
{
  "requestId": "multi-tool-demo",
  "userId": "candidate",
  "goal": "查询杭州天气并计算 17 * 23，再给出出行建议",
  "maxSteps": 4,
  "timeoutSeconds": 60
}
```

Expected trace:

1. `weather` -> local weather observation;
2. `calculator` -> `391`;
3. final answer combines weather evidence, calculation and advice.

The integration test also supplies a model that never returns `FINAL`; the runtime executes exactly two tools for `maxSteps=2` and then fails with `STEP_BUDGET_EXCEEDED`.

## Qwen protocol

The `DashScopeModelClient` calls the OpenAI-compatible endpoint:

```text
POST {DASHSCOPE_BASE_URL}/chat/completions
Authorization: Bearer ${DASHSCOPE_API_KEY}
```

The request uses `qwen-plus`, low temperature, and `response_format: {"type":"json_object"}`. The system prompt requires one of two schemas:

```json
{"type":"tool","toolName":"weather","toolInput":"杭州"}
```

```json
{"type":"final","answer":"..."}
```

Only `weather` and `calculator` are accepted. Missing fields, unsupported tools, blank output and invalid JSON are rejected. The application sends goal plus serialized tool observations, but does not ask the model to reveal chain-of-thought.

Alibaba Cloud documents the Beijing OpenAI-compatible base URL and Bearer authentication at [Model Studio API reference](https://help.aliyun.com/en/model-studio/qwen-api-via-dashscope), and documents `response_format=json_object` at [Qwen structured output](https://help.aliyun.com/en/model-studio/qwen-structured-output).

## Verification levels

Be precise about the difference:

| Level | Status | Evidence |
|---|---|---|
| Deterministic multi-tool loop | Verified | Spring Boot integration test: weather + calculator + final answer |
| Step-budget termination | Verified | never-final model stops at configured budget |
| Qwen HTTP contract | Verified without a key | local HTTP stub checks path, Bearer header, model, structured-output body, observations, parsing, invalid JSON and timeout |
| Live Qwen network call | Not run in this workspace | `DASHSCOPE_API_KEY` was absent; smoke script reports `SKIPPED` instead of fabricating success |

Run a real end-to-end call only after obtaining a valid key:

```powershell
$env:DASHSCOPE_API_KEY = 'your-private-key'
mvn clean package
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\qwen-smoke.ps1 -RequireKey
```

The script starts an isolated local application on port 18086, submits the compound task, prints the model name/status/steps/result, and stops the process. It never prints the key.

## Model governance now implemented

- classify HTTP 429/408/425/5xx, transport failures and timeouts into bounded retry semantics;
- persist per-decision outcome, latency, token usage and error classification;
- publish model latency/token/error Prometheus metrics;
- treat tool observations as untrusted and apply deterministic input/output policy checks.

See [`MODEL_GOVERNANCE.md`](MODEL_GOVERNANCE.md) for the exact failure matrix and boundaries.

## Remaining production work

- persist full structured decision metadata if audit requirements demand it, while avoiding private reasoning storage;
- use an external model gateway for quotas, routing, fallback and credential rotation;
- add resumable ownership leases for multi-instance execution;
- make side-effecting tools idempotent before claiming exactly-once business effects.

## Interview answer

> The loop is model-directed but bounded. On each iteration the model returns strict JSON for either an allowlisted tool call or a final answer. Successful tool observations are persisted and reconstructed after retries, all external I/O stays outside database transactions, and `maxSteps` plus the task deadline prevent runaway execution. I verified the Qwen HTTP contract with a local stub; I did not claim a live Qwen call because this environment had no API key.
