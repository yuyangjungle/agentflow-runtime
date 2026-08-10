# 5 分钟稳定演示脚本

## 演示目标

面试演示不是展示所有接口，而是证明三件事：

1. 系统真的在运行；
2. 可靠性机制可观察、可复现；
3. 你知道实现边界。

## 演示前准备

在项目目录执行：

```powershell
mvn clean verify
docker build -t agentflow-runtime:0.2.0 .
```

如只剩 5 分钟，不要现场重新构建镜像。提前启动：

```powershell
$env:AGENTFLOW_WRITE_TOKEN = "demo-token"
$env:AGENTFLOW_PORT = "8080"
docker compose -f compose.prod.yaml up -d --no-build
```

打开：

- 首页：`http://localhost:8080/`
- 健康检查：`http://localhost:8080/actuator/health`
- Outbox：`http://localhost:8080/api/v1/runtime/outbox`

## 0:00—0:40 首页

指着三个卡片说：

> 这是一个 Agent 长任务 Runtime，不是聊天页面。左边是可靠投递，中间是有界执行和 deadline，右边是评测与 Bad Case 反馈闭环。当前默认 Mock，保证演示不依赖外网和 API Key。

不要花时间讲 CSS。

## 0:40—1:40 正常任务与 trace

执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

讲：

> API 返回的是已接纳任务，不同步等模型。Worker 异步驱动状态机，模型和工具 IO 在数据库事务外，状态与 trace 用短事务保存。脚本展示 Prompt v1 质量失败、v2 通过、暂时故障重试、天气→计算器复合任务和 Bad Case 查询。

如果输出太长，只指出：`taskId`、`status`、`retryCount`、`Tools`（复合任务为 `weather(SUCCEEDED) -> calculator(SUCCEEDED)`）、`evaluation.passed`。

## 1:40—2:40 Outbox 指标

打开 `/api/v1/runtime/outbox`，解释字段：

- `pendingEvents`：尚未成功写入唤醒队列；
- `dispatchedEvents`：已经唤醒但仍在确认租约内；
- `consumedEvents`：Worker 已原子 claim 并确认；
- `failedEvents`：至少发生过一次 Relay 失败；
- `totalDispatchAttempts`：累计投递次数；
- `oldestOutstandingAgeMs`：最老积压年龄，生产上可做告警。

标准话术：

> 内存队列不是可靠事实来源，它只是低延迟唤醒。可靠事实在数据库 Outbox，所以队列丢失或进程重启后仍可重投。

## 2:40—4:10 强杀恢复

执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify-restart-recovery.ps1
```

预期核心输出：

```json
{
  "statusBeforeCrash": "WAITING_MODEL",
  "statusAfterRestart": "SUCCEEDED",
  "consumedEvents": 2,
  "totalDispatchAttempts": 2
}
```

讲：

> 脚本让 Mock 模型延迟 15 秒，等任务落到 WAITING_MODEL 后强杀容器。重启挂载同一 H2 数据盘，启动恢复器把中断任务重新排队并新增 Outbox，最终同一 taskId 成功。两个 consumed event 分别对应首次执行与恢复执行。

立刻补边界：

> 这是单实例恢复。多副本不能在每个实例启动时无条件重排队，需要 owner_id、lease_until 和 heartbeat 判断真正失联的 Worker。

## 4:10—5:00 代码定位

只打开四处：

1. `TaskApplicationService`：任务和 Outbox 同一个 `@Transactional` 用例。
2. `OutboxRelay`：扫描、投递、确认租约、指数退避。
3. `JdbcTaskRepository#claimQueued`：条件更新原子 claim。
4. `InterruptedTaskRecovery`：单实例恢复与旧数据补偿。

收尾：

> 我对这个版本最重要的判断是：不把重复消息当异常，而是把它作为至少一次系统的正常输入，在消费者入口做幂等。

## 演示故障预案

### 8080 被占用

```powershell
$env:AGENTFLOW_PORT = "18080"
docker compose -f compose.prod.yaml up -d --no-build
```

然后访问 `http://localhost:18080`。

### Docker Desktop 未启动

不要现场死磕。展示：

- GitHub Actions 绿色记录；
- `docs/RELIABLE_DISPATCH.md` 的故障矩阵；
- 之前保存的强杀恢复 JSON；
- 自动化测试报告。

### demo.ps1 因旧 requestId 返回历史任务

清理只属于演示的 Compose 项目或修改脚本 requestId。不要删除不确定的数据盘。

### 面试官只给 1 分钟

只展示首页、Outbox JSON 和强杀恢复结果，然后讲语义边界。

## 演示后清理

```powershell
docker compose -f compose.prod.yaml down
```

不加 `-v` 会保留数据盘。只有明确不再需要演示数据时才删除 volume。
