# 项目介绍与简历表述

## 30 秒版本

> 我做了一个 Java/Spring Boot 的 Agent 长任务运行时。它不是聊天 UI，而是解决任务如何可靠接纳、异步执行、失败恢复和评测。v0.2 用 Transactional Outbox 把任务与调度事件同事务落库，Relay 至少一次投递，Worker 用条件更新原子抢占；运行层支持有界的模型决策—工具—观察循环，并记录模型错误、延迟和 token。我用 Flyway 管理 H2/PostgreSQL schema，还用 Docker 强杀、PostgreSQL 原地升级/应用重建和 kind Pod 替换验证恢复。项目有 56 项自动化测试，并明确保留了本地队列和外部副作用幂等等生产化边界。

## 2 分钟版本

> 我想做的不是一个套 LangChain 的聊天 Demo，而是贴近 Agent 平台岗位的运行时最小闭环。入口用 `requestId` 保证幂等，任务进入显式状态机，API 只负责接纳，Worker 异步调用模型和工具，并保存 step trace、耗时、错误码、重试次数和评测结果。
>
> 第一版在数据库提交后把 taskId 放进内存队列。它能避免 Worker 读到未提交数据，但我在审查时发现仍有双写窗口：数据库已经提交，进程可能在入队前崩溃，任务会永久停在 `QUEUED`。所以 v0.2 实现了 Transactional Outbox。创建任务时，在同一个事务里写 `agent_task` 和 `task_outbox`；Relay 扫描到期事件并至少一次投递。`DISPATCHED` 不是永久成功，而是带期限的确认租约。Worker 用 `UPDATE ... WHERE status='QUEUED'` 原子 claim，成功后在同一短事务把 Outbox 标记为 `CONSUMED`，重复消息不会重复进入执行。
>
> 对 Worker 在模型调用中崩溃的场景，我做了单实例启动恢复：将 `RUNNING/WAITING/RETRYING` 任务重新排队并新增事件，还会给 v0.1 历史 `QUEUED` 孤儿任务补事件。我不是只写测试，而是让 Mock 模型延迟 15 秒，任务进入 `WAITING_MODEL` 后 `SIGKILL` Docker 容器，再挂同一数据盘重启；同一 taskId 最终成功，并消费了首次和恢复两条事件。
>
> 当前准确语义是至少一次投递加幂等消费入口，不是全链路 exactly-once。H2、单副本恢复和外部工具副作用仍是边界。生产化会换共享 MySQL/PostgreSQL、RocketMQ，并加 owner lease、heartbeat、死信和 OpenTelemetry。
>
> 我还对同一 Docker 约束做了三轮前后压测。瓶颈是原 Worker 每 100ms 串行处理一个任务，并导致五秒 Outbox 租约在排队时过期。改成固定四线程、有界队列和批量分发后，完成吞吐中位数从 8.24 提升到 28.27 tasks/s，P95 从 21.45 秒降到 4.80 秒，代表样本的投递次数从 533 降到 200；同时增加 Prometheus 的任务、Worker 和 Outbox 指标。这是本机 Mock 模型结果，我不会外推成生产容量。

## 5 分钟结构

不要逐个类背诵，按“问题—设计—证据—边界”讲：

1. 问题：Agent 是长任务，延迟不稳定、会失败、需要恢复和追踪。
2. 基线：幂等 API、状态机、异步 Worker、trace、有限重试、deadline、自动评测。
3. 核心 bug：数据库提交与内存入队不是原子操作。
4. v0.2：同事务 Outbox、Relay 租约重投、原子 claim、同事务 ack。
5. 故障矩阵：提交前、入队前、入队后、claim 前、claim 后分别如何恢复。
6. 验证：56 tests、Flyway 旧库升级、PostgreSQL 17、复合目标/步骤预算、模型错误治理、千问 HTTP 契约、Docker `SIGKILL`、kind/PVC/Pod 自愈、GitHub Actions。
7. 边界：单实例、H2、没有 RocketMQ/Nacos/ACK 实接；无千问 Key，未做真实模型调用；无反思/多智能体。
8. 演进：共享数据库与 MQ、分布式 lease、下游幂等、指标与 SLO。
9. 性能：先用基线定位串行消费与租约放大，再用有界并发优化；三轮同条件复测并说明测量边界。

## 简历 bullet（推荐版本）

> **AgentFlow Runtime｜Java 17 / Spring Boot / PostgreSQL / Flyway / Docker / Kubernetes** 设计并实现面向 Agent 长任务的异步运行时，支持有界模型决策—工具—观察循环、requestId 幂等接纳、显式状态机、deadline、有限重试、step trace、模型调用审计与规则评测；以 Transactional Outbox、确认租约、原子 claim 和 worker lease 实现至少一次投递与所有者围栏；通过 56 项测试、Flyway 旧库升级、PostgreSQL 应用重建、Docker `SIGKILL`、kind Pod 自愈/PVC 存续及千问 HTTP 契约测试验证。

## 更短的一行版本

> 实现有界多工具 Agent 长任务运行时，以 Transactional Outbox、租约重投、原子 claim 和 worker lease 提升可靠性，补充 PostgreSQL/Flyway、模型错误分类和 token/延迟审计，并通过数据库升级、Docker/kind 故障实验、千问契约与 56 项测试验证。

## “项目是不是 AI 写的”回答

> 我重度使用 Codex 提升编码和审查效率，但需求定义、可靠性不变量、验证矩阵和取舍由我负责。我不会把生成代码当成完成：例如第一版 afterCommit 看起来合理，我通过崩溃窗口审查发现它仍可能丢调度；又在完整测试里发现多个 Spring Context 共用 H2 导致跨 Worker 抢任务，最后改成每个测试上下文独立数据库。我的重点是能解释代码为什么这样写、哪条测试证明什么、还有哪些边界。

## 不要这样说

- 错误：“保证 exactly-once。”
  - 正确：“至少一次投递；Worker 入口幂等。外部副作用还需下游幂等。”
- 错误：“这是分布式高可用平台。”
  - 正确：“当前是单实例可验证原型，分布式演进路径明确。”
- 错误：“用了 RocketMQ/Nacos/Kubernetes。”
  - 正确：“提供接口或清单映射，但尚未真实接入/成功部署。”
- 错误：“实现了完整自主 Agent/ReAct 和真实千问联调。”
  - 正确：“实现了有界的 tool/action/observation 循环和千问 HTTP 契约测试；没有反思、多智能体或真实 Key 联调。”
