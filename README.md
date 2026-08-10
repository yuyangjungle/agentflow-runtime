# AgentFlow Runtime

[![CI](https://github.com/yuyangjungle/agentflow-runtime/actions/workflows/ci.yml/badge.svg)](https://github.com/yuyangjungle/agentflow-runtime/actions/workflows/ci.yml)

面向长任务的最小云原生 Agent 运行、调度与反馈平台。

## 项目目标

实现一个可运行、可观察、可解释的 Agent Runtime，而不是普通聊天 Demo。系统接收任务后先持久化并排队，由 Worker 异步执行受控 Agent 工作流，记录每一步轨迹，处理有限重试，并在结束后执行规则评测。

## 一句话数据流

`POST /tasks -> 保存任务 -> 加入队列 -> Worker -> Agent/Tool -> 保存步骤与结果 -> Evaluator -> 查询任务与轨迹`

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
4. API 与 Worker 解耦的异步执行。
5. 保存最大步骤、任务级超时和重试预算；当前 MVP 是单 Tool step，完整多步 Agent loop 尚未实现。
6. 天气工具和计算器工具。
7. H2 持久化任务、步骤和评测结果。
8. 确定性规则评测与 Bad Case 记录。
9. Mock 模型保证离线稳定演示。
10. 单元测试、集成测试和三段演示脚本。

## 暂不进入 MVP

- Nacos 真实接入
- RocketMQ 真实接入
- Higress 真实部署
- Kubernetes 实际集群
- 多智能体
- 向量数据库与复杂 RAG
- 复杂业务管理前端

这些能力只在核心闭环通过后，以适配器或部署材料的方式加入。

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
- 本地有界队列与异步 Worker。
- Mock 模型选择天气或计算器工具。
- 临时故障有限重试后成功。
- 永久故障耗尽重试预算后失败。
- 所有路径均由自动化测试覆盖。
- 任务终态后自动执行确定性规则评测。
- 质量失败或运行失败自动沉淀为 Bad Case。
- 本地 Prompt Registry 提供 `travel-agent:1.0.0` 与 `1.1.0`。
- 同一任务回放已验证 v1 评测失败、v2 评测通过的数据反馈闭环。
- 8 路并发创建请求已验证返回同一任务，仅发布一次调度消息。
- 本地队列消息只在数据库事务提交后发布，避免 Worker 读到尚未提交的任务。
- 模型与工具调用运行在数据库事务之外；状态写入使用短事务。
- `timeoutSeconds` 作为整个任务的 wall-clock deadline，超时会中断当前执行并落为 `TASK_TIMEOUT`。
- `FAILED` 是不可逆终态；人工重放应创建新的 task/attempt，而不是静默复活旧任务。
- 未知 Worker 异常会持久化失败轨迹并进入 `FAILED`，不会永久卡在中间状态。
- Docker Compose 已完成容器构建、首页、健康检查和完整 Demo 回归；共 30 项自动化测试。
- GitHub Actions 在 Java 17 上执行测试、打包和容器构建。

## 当前外部依赖策略

当前运行不需要模型 Key、天气 API、云数据库或云账号。真实通义千问、AgentScope Java、Nacos、RocketMQ、Higress 和 Kubernetes 将在核心反馈闭环稳定后按适配器逐步接入，避免外部服务影响基础演示。

通义千问适配器已提供，但默认不启用。将 `AGENTFLOW_MODEL_PROVIDER` 设为 `qwen` 并配置 `DASHSCOPE_API_KEY`、`DASHSCOPE_BASE_URL` 后才会访问百炼 OpenAI 兼容接口。Mock与真实模型共享同一`ModelClient`边界。
