# 项目状态与面试演示清单

更新时间：2026-08-11

## 结论

核心闭环已经可以本地运行和演示。默认使用 Mock 模型和 Mock 天气工具，因此不依赖 API Key、云账号或外网。真实通义千问适配器已经实现，但未在没有用户密钥的情况下冒险调用。

最新自动化验证结果：56 个测试，0 failures，0 errors，0 skipped。

## 一分钟项目介绍

AgentFlow Runtime 是一个面向长任务的最小 Agent 运行与反馈平台。API 通过 `requestId` 幂等接纳任务，并在同一事务写入任务与 Outbox；Relay 至少一次投递唤醒，Worker 原子 claim 防止重复执行。异步 Worker 驱动显式状态机、调用模型与工具、记录 trace，并对暂时性故障做有限重试。任务结束后，Evaluator 自动判断质量并沉淀 Bad Case。

它重点回答的不是“如何做一个聊天页面”，而是“Agent 任务如何可靠运行、如何追踪、如何失败恢复、如何持续评测迭代”。

## 技术栈及作用

| 技术 | 当前用途 | 面试时的准确说法 |
| --- | --- | --- |
| Java 17 | 业务代码目标版本 | 服务端主语言 |
| Spring Boot 3.5 | 应用装配、配置和生命周期 | 快速构建可运行服务 |
| WebFlux / Netty | HTTP API | 当前接口层是响应式；JDBC 仍为阻塞式，生产化会隔离线程池或改 R2DBC |
| Spring Data JDBC / JdbcTemplate | 数据访问 | 保持 SQL 和持久化行为透明 |
| H2 | 本地任务、步骤、评测、Bad Case 存储 | 为一天 MVP 选择；生产环境应换 MySQL/PostgreSQL |
| Transactional Outbox + 有界内存队列 | 可靠投递事实与 Worker 唤醒 | 已实现 at-least-once 与原子 claim；生产下游换 RocketMQ |
| Scheduled dispatcher + bounded Worker pool | 异步任务消费 | 批量分发到固定四线程池，驱动状态机、工具执行、重试和评测，并以有界队列施加背压 |
| ModelClient 端口 | Mock/千问切换 | 用适配器隔离模型供应商 |
| 有界 Agent loop | 模型决策、工具执行、观察反馈、最终回答 | 支持复合目标与 `maxSteps` 硬终止；不存储思维链，不声称开放式自治 |
| DashScope OpenAI-compatible API | 可选真实千问调用 | JSON 决策、Bearer、超时和非法响应已做本地契约测试；无 Key，未声称真实调用成功 |
| Docker / Compose | 镜像与本地部署材料 | 已实际完成镜像构建、容器启动、健康检查、生产配置和持久化重启验证 |
| Kubernetes / kind | Deployment、Service、ConfigMap、Secret、PVC 与探针 | 已在 kind Kubernetes 1.34 完成 rollout、鉴权任务、非 root/只读根目录、Pod 自愈和 PVC 数据存续验证；仍是单节点单副本，不声称生产高可用 |
| Flyway | 版本化数据库迁移 | 空 H2/PostgreSQL 运行 V1；旧 PostgreSQL schema 自动 baseline 0 后运行幂等 V1 |
| JUnit 5 / Spring Boot Test | 单元与集成测试 | 56 个测试全部通过；覆盖事务回滚、投递失败、租约重投、并发 claim、owner fencing、慢调用心跳、旧数据补偿、Flyway 升级、重启恢复、Worker 并发、Agent loop、模型治理、PostgreSQL、千问契约、Prometheus 与 Kubernetes |
| Actuator + Micrometer Prometheus | 健康检查与运行指标 | 提供 `/actuator/health`、任务吞吐/耗时、Worker 队列及 Outbox 投递指标 |

## 和岗位 JD 的映射

- 运行：显式任务状态机与异步 Worker。
- 通信/调度：HTTP 接入、Transactional Outbox、Relay、有界唤醒队列、原子消费者。
- 存储：任务、执行步骤、评测结果和 Bad Case 持久化。
- 上下文与 Prompt：本地 Prompt Registry 和版本选择。
- Agent 编排：模型每轮选择 allowlist 工具或结束，成功观察持久化并可在重试/恢复后重建。
- 反馈处理：确定性评测、失败原因、Bad Case、版本回放。
- 可观测：taskId/stepId 日志上下文、步骤耗时与错误码、Prometheus Counter/Timer/Gauge。
- 性能证据：同约束三轮本地压测中，完成吞吐中位数从 8.24 提升至 28.27 tasks/s（3.43x），P95 从 21.45 s 降至 4.80 s；明确不外推为生产容量。
- 高可用思考：有限重试、幂等键、优雅停机、健康检查，以及对当前单机限制的明确认识。

## 五分钟演示

在项目根目录执行：

```powershell
mvn spring-boot:start -q
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
mvn spring-boot:stop -q
```

脚本依次展示：

1. Prompt v1：任务技术上成功，但评测因缺少证据和建议失败，进入 Bad Case。
2. Prompt v2：同类任务成功且评测通过，形成版本迭代闭环。
3. 暂时性故障：经历一次 `RETRYING` 后成功。
4. Bad Case 查询：能够看到质量失败样本及原因。

测试命令：

```powershell
mvn test
```

## 外部 API 与平台

明晚稳定演示不需要接任何外部 API 或 App。

若要演示真实千问，必须由用户自己提供 DashScope API Key，并设置：

```powershell
$env:AGENTFLOW_MODEL_PROVIDER = "qwen"
$env:DASHSCOPE_API_KEY = "用户自己的密钥"
$env:DASHSCOPE_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:DASHSCOPE_MODEL = "qwen-plus"
```

不要把 Key 写入代码、README、Git 或截图。仓库已经推送到 `yuyangjungle/agentflow-runtime`，公开部署仍只能通过环境变量或 Secret 注入密钥。

## AgentScope 的准确边界

当前没有把 AgentScope 加入编译依赖。原因是核心运行时、状态机、工具、追踪和评测都由项目自己实现，更便于在面试中解释；同时当前网络未能完整下载 AgentScope 2.0.2 的 JAR 与传递依赖。下一步可以增加一个可选 AgentScope 适配器，但不能在当前版本中声称“已接入 AgentScope”。

面试时可以说：

> 我先把 Agent Runtime 的可靠执行和反馈闭环做成框架无关的核心，模型侧通过 ModelClient 解耦。后续可以把 AgentScope ReActAgent 放进适配层，而不改任务状态机、队列、trace 和 evaluator。

## 当前限制与生产化路线

当前仍只能安全运行单 Worker 副本；PostgreSQL 已提供共享数据，但队列与恢复归属仍是进程本地状态。生产化优先顺序：

1. ~~H2 换 PostgreSQL。~~ 已在 PostgreSQL 17/Testcontainers/Compose 验证，生产还需迁移工具。
2. Relay 下游从本地队列换 RocketMQ/Kafka（Outbox 保留）。
3. ~~引入 owner 租约、心跳和超时扫描。~~ 已完成数据库所有权、续租、过期接管与旧 owner 写入 fencing；死信队列和外部 MQ 仍未完成。
5. Nacos 管理配置和服务发现，Higress/MSE 承担网关鉴权、限流和模型路由。
6. OpenTelemetry 补齐跨服务 trace 和指标。
7. 再扩展 RAG、长期记忆、多 Agent 与 AgentScope 编排。

## 最容易被追问的三个问题

### 为什么不直接同步调用模型？

模型和工具延迟不稳定，长连接会占用资源且客户端断开会使结果语义复杂。先持久化再异步执行，可以查询状态、重试和恢复，也方便限流与削峰。

### 为什么现在不能多副本？

PostgreSQL owner 租约已经解决执行期任务归属、过期接管和旧 Worker 状态覆盖问题，但本地唤醒队列仍不是跨实例消息基础设施，外部工具副作用也需要幂等键。Deployment 暂设一个副本是诚实的安全边界；换共享消息队列并完成真实双实例故障实验后再横向扩展。

### 如何保证任务不丢？

当前版本在同一事务写任务和 Outbox，Relay 对未确认事件租约重投；Worker 用条件更新原子 claim，并写入 owner 租约、定时心跳续租。恢复器只接管过期任务，所有状态写入都受 owner 与有效期 fencing。队列满只会触发 Outbox 退避，不会丢投递意图；跨实例传输仍需要外部 MQ。

## 本轮可靠性修正

- `FAILED` 已统一为不可逆终态，避免与 `isTerminal()` 语义冲突。
- 创建与自动重试都在业务事务内追加 Outbox 事件。
- Relay 通过确认租约至少一次投递，队列失败指数退避。
- Worker 原子 claim 并同事务确认 Outbox；单实例启动恢复中断任务。
- Worker 使用显式短事务 claim/保存状态，模型和工具调用不跨数据库事务。
- `timeoutSeconds` 现在限制从任务创建开始的 wall-clock 时间，超时会取消执行并持久化 `TASK_TIMEOUT`。
- 未知 Worker 异常会落失败步骤、错误码和评测结果，不再只记录日志后把任务遗留在中间状态。
- 当前已实现有界的决策—工具—观察循环，`maxSteps` 限制工具调用次数；尚未实现反思、自我纠错、多智能体或开放式长期规划。
