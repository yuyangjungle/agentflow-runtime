# AgentFlow Runtime

[![CI](https://github.com/yuyangjungle/agentflow-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/yuyangjungle/agentflow-runtime/actions/workflows/ci.yml)

## Latest reliability increment

In-flight tasks now use database-backed worker ownership leases: unique owner IDs, heartbeat renewal, expired-only recovery and owner-fenced state writes. The implementation is covered by 56 tests, including a slow-model heartbeat scenario and PostgreSQL 17 Flyway V2 migration. This is deliberately not described as end-to-end exactly-once; external tool side effects still require idempotency and the local wake-up queue remains single-node infrastructure. See [`docs/WORKER_LEASES.md`](docs/WORKER_LEASES.md).

## Performance snapshot

Under a repeatable local Docker workload (1 CPU, 768 MiB, 200 tasks, concurrency 20), bounded four-thread worker execution raised median completion throughput from **8.24 to 28.27 tasks/s (3.43x)** and reduced median-run P95 end-to-end latency from **21.45 s to 4.80 s**. Prometheus metrics are available at `/actuator/prometheus`. See [`docs/PERFORMANCE_REPORT.md`](docs/PERFORMANCE_REPORT.md) for raw samples, methodology, and limitations.

面向长任务的最小云原生 Agent 运行、调度与反馈平台。

## 项目目标

实现一个可运行、可观察、可解释的 Agent Runtime，而不是普通聊天 Demo。系统接收任务后先持久化并排队，由 Worker 异步执行受控 Agent 工作流，记录每一步轨迹，处理有限重试，并在结束后执行规则评测。

## 一句话数据流

`POST /tasks -> 同事务保存任务与 Outbox -> Relay 唤醒 -> Worker 原子 claim -> Agent/Tool -> 保存结果 -> Evaluator`

## 快速开始

```powershell
mvn test
mvn package
docker compose up -d --build
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

启动后访问 `http://localhost:8080/` 查看项目首页，访问 `/actuator/health` 查看 Runtime 健康状态。

## MVP 必须实现

1. 使用 `requestId` 幂等创建任务。
2. 查询任务状态、结果和执行轨迹。
3. 显式任务状态机。
4. Transactional Outbox 可靠任务投递、租约重投与 Worker 原子 claim。
5. 保存最大步骤、任务级超时和重试预算；执行有界的模型决策—工具—观察循环，支持复合目标和步骤预算终止。
6. 天气工具和计算器工具。
7. H2 持久化任务、步骤和评测结果。
8. 确定性规则评测与 Bad Case 记录。
9. Mock 模型保证离线稳定演示。
10. 单元测试、集成测试和三段演示脚本。
11. 模型 429/5xx/超时错误分类、任务级有限重试、调用审计和 token/延迟指标。
12. 将工具观察视为不可信输入，阻断基础指令覆盖与疑似凭证泄漏。

## 暂不进入 MVP

- Nacos 真实接入
- RocketMQ 真实接入
- Higress 真实部署
- Kubernetes 多节点/多副本高可用
- 多智能体
- 向量数据库与复杂 RAG
- 复杂业务管理前端

其中单节点 kind 部署、PVC 持久化和 Pod 自愈已在核心闭环后完成验证；其余能力只以适配器或部署材料的方式逐步加入。

## 技术基线

- Java 17 目标字节码（本机使用 JDK 21）
- Spring Boot 3
- Maven
- H2
- Spring Data JDBC
- 模型适配边界（Mock 与可选 DashScope/通义千问适配器）
- JUnit 5
- OpenAPI 3.0.3
- Actuator

## 完成定义

只有同时满足以下条件，MVP 才算完成：

- `mvn test` 全部通过。
- 应用可以从干净状态启动。
- 重复 requestId 不产生重复任务。
- 正常任务最终进入 `SUCCEEDED`。
- 故障注入任务至少经历一次 `RETRYING` 后成功。
- 永久失败任务进入 `FAILED` 并保留错误轨迹。
- 可以查询每一步工具调用和耗时。
- 自动评测能够生成成功或 Bad Case 结果。
- 演示不依赖真实模型或外部天气 API。

## 真实性边界

本项目是单机最小实现，用于验证 Agent Runtime 的核心抽象和可靠性机制。未经过大规模压测，不宣称是生产级高并发分布式系统。生产扩展会映射到 RocketMQ、Nacos、Higress/MSE 和 Kubernetes，但只有真实运行和验证过的能力才标记为已实现。

## 当前已验证能力

- Spring Boot 启动、健康检查和可执行 JAR 打包。
- H2 任务与步骤持久化。
- `requestId` 幂等创建任务。
- HTTP 创建、查询任务和查询步骤轨迹。
- 数据库 Outbox、Relay、本地有界唤醒队列与异步 Worker。
- Mock 模型选择天气或计算器工具。
- 临时故障有限重试后成功。
- 永久故障耗尽重试预算后失败。
- 所有路径均由自动化测试覆盖。
- 任务终态后自动执行确定性规则评测。
- 质量失败或运行失败自动沉淀为 Bad Case。
- 本地 Prompt Registry 提供 `travel-agent:1.0.0` 与 `1.1.0`。
- 同一任务回放已验证 v1 评测失败、v2 评测通过的数据反馈闭环。
- 8 路并发创建请求已验证返回同一任务，仅发布一次调度消息。
- 任务与 Outbox 事件在同一数据库事务落库，不存在“任务成功但事件未写入”的双写窗口。
- Relay 使用确认租约重复投递；队列满时指数退避，未确认事件到期后重新进入投递。
- Worker 通过 `UPDATE ... WHERE status='QUEUED'` 原子 claim，重复消息只有一个执行者。
- Worker claim 与 Outbox `CONSUMED` 确认在同一短事务完成。
- 单实例异常退出后，启动恢复器会把 `RUNNING/WAITING/RETRYING` 任务重新排队并写入新 Outbox 事件。
- 模型与工具调用运行在数据库事务之外；状态写入使用短事务。
- `timeoutSeconds` 作为整个任务的 wall-clock deadline，超时会中断当前执行并落为 `TASK_TIMEOUT`。
- `FAILED` 是不可逆终态；人工重放应创建新的 task/attempt，而不是静默复活旧任务。
- 未知 Worker 异常会持久化失败轨迹并进入 `FAILED`，不会永久卡在中间状态。
- `/api/v1/runtime/outbox` 可查询积压、投递中、已消费、失败和投递次数。
- 启动恢复会补齐 v0.1 历史数据中没有活动 Outbox 的 `QUEUED` 任务。
- 模型调用审计可通过 `/api/v1/tasks/{taskId}/model-calls` 查询决策类型、延迟、token、错误码和可重试语义。
- Prometheus 暴露模型调用耗时、token 与分类错误指标；Mock 模型的 token 为 0，不伪造用量。
- 千问 429/408/425/5xx 与传输/超时错误可重试，其他 4xx 和非法决策按永久错误终止。
- 工具观察在进入下一轮模型上下文前执行长度与指令覆盖检查，最终答案执行疑似凭证泄漏检查。
- PostgreSQL 17 已通过 Testcontainers 全链路测试和应用容器重建持久化实验；共享存储不等于多 Worker 副本已安全。
- Flyway V1 已验证空库迁移、旧 PostgreSQL schema baseline 升级及保留卷数据不丢。
- Docker Compose 已完成容器构建、首页、健康检查和完整 Demo 回归；共 54 项自动化测试。
- kind Kubernetes 1.34 已完成真实 rollout、PVC、探针、Token、非 root/只读根目录、任务执行与 Pod 自愈验证。
- GitHub Actions 在 Java 17 上执行测试、打包和容器构建。

## 当前外部依赖策略

当前默认运行不需要模型 Key、天气 API、云数据库或云账号。Outbox 已在 H2 与 PostgreSQL 17 上真实验证；RocketMQ 仍是可替换的下游传输，不是可靠性的唯一来源。kind 单节点 Kubernetes 已验证；真实通义千问、AgentScope Java、Nacos、RocketMQ、Higress 和多副本 Kubernetes 架构后续按适配器逐步接入。

可靠投递原理、崩溃窗口矩阵与面试讲法见 [`docs/RELIABLE_DISPATCH.md`](docs/RELIABLE_DISPATCH.md)。
Kubernetes 一键验证、资源取舍与故障排查见 [`docs/KUBERNETES_RUNBOOK.md`](docs/KUBERNETES_RUNBOOK.md)。
有界 Agent loop、千问 JSON 决策协议与验证边界见 [`docs/AGENT_LOOP_AND_QWEN.md`](docs/AGENT_LOOP_AND_QWEN.md)。
模型错误分类、用量审计与内容安全边界见 [`docs/MODEL_GOVERNANCE.md`](docs/MODEL_GOVERNANCE.md)。
PostgreSQL 驱动兼容性与应用重建持久化证据见 [`docs/POSTGRES_VALIDATION.md`](docs/POSTGRES_VALIDATION.md)。
Flyway 空库/旧库升级策略与保留卷证据见 [`docs/FLYWAY_MIGRATIONS.md`](docs/FLYWAY_MIGRATIONS.md)。
完整面试作战包（项目介绍、演示、追问题库、Coding 速补与模拟面试）见 [`docs/interview/README.md`](docs/interview/README.md)。

通义千问适配器已提供，但默认不启用。将 `AGENTFLOW_MODEL_PROVIDER` 设为 `qwen` 并配置 `DASHSCOPE_API_KEY` 后才会访问百炼 OpenAI 兼容接口；默认北京地址可由 `DASHSCOPE_BASE_URL` 覆盖。Mock 与真实模型共享同一 `ModelClient` 决策边界。当前已完成本地 HTTP 契约验证；因工作区没有 Key，未声称真实千问调用成功。
