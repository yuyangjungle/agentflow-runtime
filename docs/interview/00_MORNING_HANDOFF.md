# 睡醒后的项目交接单

## 先记住最终结论

你现在可以诚实地说：

> 我实现了一个 Java/Spring Boot Agent 长任务运行时。任务与 Outbox 同事务落库，Relay 至少一次投递，Worker 原子 claim；运行层用有界的模型决策—工具—观察循环处理复合目标，并持久化 trace、评测和 Bad Case。模型侧区分可重试/永久错误，记录延迟和 token，并对不可信工具观察做基础策略检查。我用 Flyway 管理 H2/PostgreSQL schema，并实现 owner 租约、心跳、过期接管和旧 Worker 写入 fencing；用 56 项测试、Docker 强杀、PostgreSQL 原地升级和应用重建、三轮前后压测、kind Pod 自愈/PVC 存续及千问 HTTP 契约测试验证。当前仍是单 Worker 副本和本地唤醒队列；没有把它包装成 RocketMQ/ACK 生产平台，也没有伪称真实千问调用成功。

## 已验证事实

| 方向 | 已完成证据 | 准确边界 |
|---|---|---|
| 可靠投递 | Transactional Outbox、租约重投、原子 claim、同事务 ack、Docker `SIGKILL` 恢复 | at-least-once + 幂等入口，不是全链路 exactly-once |
| Agent Runtime | weather→calculator 复合目标、观察反馈、`maxSteps` 终止、deadline、retry、trace | 有界 action/observation loop；无反思、多智能体、开放式自治 |
| 性能 | 相同本机约束三轮中位数：8.24→28.27 tasks/s（3.43x），P95 21.45s→4.80s | Mock 模型、单机 H2，不是生产容量 |
| 可观测 | Prometheus 任务、完成耗时、Worker、Outbox、Agent 决策/工具/预算指标 | 尚未接集中 Prometheus/Grafana/OTel Collector |
| Kubernetes | kind K8s 1.34 rollout、PVC Bound、探针、401、非 root/只读根、删除 Pod 后数据仍在 | 单节点单副本，不是 ACK、多节点或无停机高可用 |
| 千问 | OpenAI-compatible Bearer、JSON output、观察上下文、白名单、非法 JSON、超时契约测试 | 工作区无 Key；live smoke 明确为 SKIPPED |
| PostgreSQL | PostgreSQL 17 全链路、JDBC 时间兼容、应用容器重建后 task/step/model-call 仍存在 | 共享存储已验证；多 Worker owner lease 未实现 |
| Flyway | 空库 V1→V2、旧 schema baseline 0→V1→V2、保留卷 task/trace 不丢 | 自动 baseline 仅用于从 pre-Flyway 原型过渡 |
| Worker 租约 | owner ID、心跳、过期接管、fenced writes；300ms 租约下 800ms 慢调用仅执行一次 | 不是外部副作用 exactly-once；仍需工具幂等与外部 MQ |
| 自动化 | 56 tests / 25 suites / 0 failures / 0 errors / 0 skipped | GitHub CI 仍以各层草稿 PR 独立复验 |

## 面试前 60 分钟顺序

1. 10 分钟：读本页和 [`06_ONE_PAGE_CHEATSHEET.md`](06_ONE_PAGE_CHEATSHEET.md)。
2. 10 分钟：口述 [`01_PROJECT_PITCH.md`](01_PROJECT_PITCH.md) 的 30 秒、2 分钟版本。
3. 10 分钟：照 [`02_DEMO_SCRIPT.md`](02_DEMO_SCRIPT.md) 演示一次。
4. 15 分钟：只看 `TaskApplicationService`、`OutboxRelay`、`AgentWorker`、`DashScopeModelClient`。
5. 10 分钟：背 Outbox 崩溃窗口、K8s readiness/liveness/PVC、线程池/背压。
6. 5 分钟：做一道哈希表或双指针 Easy，练“先澄清—思路—复杂度—边界用例”。

## 五分钟演示

在项目目录：

```powershell
mvn clean verify
docker build -t agentflow-runtime:0.2.0 .
docker compose down
$env:AGENTFLOW_WRITE_TOKEN = "demo-token"
docker compose -f compose.prod.yaml up -d --no-build
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

浏览器打开：

- `http://localhost:8080/`
- `http://localhost:8080/actuator/health`
- `http://localhost:8080/actuator/prometheus`
- `http://localhost:8080/api/v1/runtime/outbox`

重点展示输出：

- Prompt v1 评测失败、v2 通过；
- 临时失败 `weather(FAILED) -> weather(SUCCEEDED)`；
- 复合目标 `weather(SUCCEEDED) -> calculator(SUCCEEDED)`；
- Outbox 已消费、Agent 决策/工具指标增长。

如果 Docker 出问题，不现场重装。展示 GitHub CI、性能报告、kind 验证记录和测试报告。

## 四处代码怎么讲

1. `TaskApplicationService#create`
   - `requestId` 幂等；任务和 Outbox 在一个数据库事务。
2. `OutboxRelay#relay`
   - 扫 due event；投递成功进入带期限的 `DISPATCHED`，失败指数退避。
3. `AgentWorker#process`
   - 原子 claim；恢复历史观察；模型返回 TOOL/FINAL；外部 IO 不占数据库事务；步骤预算硬终止。
4. `DashScopeModelClient#decide`
   - Bearer；`response_format=json_object`；严格字段解析；只允许 weather/calculator；无 Key 不启动 qwen provider。

## 和岗位 JD 的对应关系

- 运行/调度：显式状态机、Outbox、Worker pool、deadline、retry、恢复。
- 通信：HTTP API、本地有界唤醒队列；解释如何替换 RocketMQ。
- 存储：task/outbox/step/evaluation/bad_case；PVC 保留 H2。
- Context/Skill/Memory：Prompt 版本、Tool Registry、持久化观察；长期记忆仍未实现。
- 数据飞轮：规则评测、Bad Case、Prompt v1/v2 回放。
- 高并发：有界线程池、背压、原子 claim、基线/优化/复测。
- 可观测：结构化日志、Actuator、Prometheus Counter/Timer/Gauge。

## 遇到不会的问题

用这个句式：

> 这个点我没有真实实现，所以先不下结论。按当前架构，我会先定义失败语义和不变量，再通过最小实验验证。比如多副本恢复，我会加 owner lease/heartbeat，而不是让每个实例启动时都重排所有 RUNNING 任务。

这比硬背术语更可信。

## 绝对不要说

- “部署到了阿里云 ACK”——实际是本地 kind。
- “接入了 RocketMQ/Nacos/Higress”——只有演进设计。
- “真实千问已经跑通”——只有无密钥 HTTP 契约；live smoke 被跳过。
- “完整 ReAct/自主 Agent”——是有界工具—观察循环，无反思/多 Agent。
- “生产级 3.43 倍性能提升”——是同机 Mock 对照实验。
- “exactly-once”——只能说至少一次投递和消费者入口幂等。

## GitHub 状态

最终代码分支：`codex/worker-owner-leases`。

草稿 PR 是有依赖的堆叠，不要逆序合并：

1. PR #1 `codex/public-deployment`
2. PR #2 `codex/transactional-outbox`
3. PR #3 `codex/interview-package`
4. PR #4 `codex/performance-observability`
5. PR #5 `codex/kubernetes-runbook`
6. PR #6 `codex/agent-loop-qwen-contract`
7. PR #7 `codex/model-governance`
8. PR #8 `codex/postgres-runtime`
9. PR #9 `codex/flyway-migrations`
10. PR #10 `codex/worker-owner-leases`

本次自动工作没有合并任何 PR。你审核后再决定是否按顺序合并；面试前可直接展示最终分支和各 PR 的验证记录。
