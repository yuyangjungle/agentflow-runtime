# Architecture

## 组件

```text
Client / Swagger
       |
       v
TaskController
       |
       v
TaskApplicationService ----> agent_task + task_outbox（同一事务）
                                  |
                                  v
                             OutboxRelay
                                  |
                                  v
                         LocalTaskQueue（唤醒提示）
       |
       v
AgentWorker
       |
       v
Bounded Agent loop ----> ModelClient (Mock / Qwen JSON decision)
       |                ToolRegistry
       |                persisted ToolObservation
       |                maxSteps + deadline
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
| H2 Outbox + LocalTaskQueue | MySQL/PostgreSQL Outbox + RocketMQ |
| LocalPromptRegistry | Nacos Prompt Registry |
| Direct ModelClient | Higress/MSE AI Gateway |
| 单机 API/Worker | Kubernetes 独立 Deployment |
| H2 | PostgreSQL/MySQL + 备份恢复 |
| 结构化日志 | OpenTelemetry Trace/Metrics/Logs |

## 扩容设计

API 根据请求量扩容；Worker 根据队列积压、任务等待时间和运行任务数扩容。Worker 不对外暴露 Service，只主动消费任务。

## 关键设计取舍

1. 任务与 Outbox 事件同事务持久化，Relay 在事务外投递，关闭数据库/队列双写窗口。
2. API 不同步等待 Agent 长任务完成。
3. 使用显式状态机，使重试、取消、恢复和排查可解释。
4. 使用端口/适配器隔离本地组件与阿里云生产组件。
5. Mock 模型和工具保证面试演示确定、可重复。
6. claim、状态和结果分别使用短事务；模型与工具外部 IO 不持有数据库事务。
7. 任务 wall-clock deadline 由有界执行线程池强制执行，超时阶段会被取消。
8. Relay 采用 at-least-once 唤醒语义；Worker 用条件更新原子 claim，实现任务执行入口幂等。
9. `DISPATCHED` 只是带期限的租约，不是永久成功；Worker 未确认时事件会再次投递。
10. 单实例启动时恢复中断状态并创建新事件；多副本恢复必须升级为实例租约/心跳扫描。
11. Agent 每轮只接受 `TOOL` 或 `FINAL` 决策；工具调用受 `maxSteps` 限制，成功观察持久化并在重试/恢复后重建。
12. 不存储模型私有思维链；当前是有界 action/observation loop，不声称反思、多智能体或开放式自治。
