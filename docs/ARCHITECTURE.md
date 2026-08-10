# Architecture

## 组件

```text
Client / Swagger
       |
       v
TaskController
       |
       v
TaskApplicationService ----> H2 Repositories
       |
       v
TaskQueue
       |
       v
AgentWorker
       |
       v
AgentRuntime ----> ModelClient
       |          ToolRegistry
       |          PromptRegistry
       v
Evaluator ----> EvaluationResult / BadCase
```

## 控制面

Prompt、工具、模型、最大步骤、超时和重试属于控制面。MVP 使用本地实现；生产映射到 Nacos/AI Registry。

## 数据面

任务创建、排队、模型调用、工具执行、轨迹记录和结果返回属于数据面。生产环境可通过 RocketMQ 解耦，并经 Higress/MSE AI Gateway 访问模型。

## 云原生映射

| MVP | 生产扩展 |
|---|---|
| LocalTaskQueue | RocketMQ |
| LocalPromptRegistry | Nacos Prompt Registry |
| Direct ModelClient | Higress/MSE AI Gateway |
| 单机 API/Worker | Kubernetes 独立 Deployment |
| H2 | PostgreSQL/MySQL + 备份恢复 |
| 结构化日志 | OpenTelemetry Trace/Metrics/Logs |

## 扩容设计

API 根据请求量扩容；Worker 根据队列积压、任务等待时间和运行任务数扩容。Worker 不对外暴露 Service，只主动消费任务。

## 关键设计取舍

1. 先持久化再排队，保证请求已被记录。
2. API 不同步等待 Agent 长任务完成。
3. 使用显式状态机，使重试、取消、恢复和排查可解释。
4. 使用端口/适配器隔离本地组件与阿里云生产组件。
5. Mock 模型和工具保证面试演示确定、可重复。
