# 可靠任务投递 v0.2：原理、验证与面试讲法

## 先说结论

v0.1 的 `afterCommit -> LocalTaskQueue` 只能保证 Worker 不会读取未提交任务，不能保证已提交任务一定入队。v0.2 将 `task_outbox` 变成可靠事实来源，内存队列降级为可丢、可重复的唤醒提示。

系统采用：

- 任务与事件同事务写入；
- Relay 至少一次投递；
- 带期限的投递确认租约；
- Worker 条件更新原子 claim；
- claim 与 Outbox 消费确认同事务；
- 单实例启动恢复中断任务。

## 数据流

```mermaid
sequenceDiagram
    participant API
    participant DB as H2 / task + outbox
    participant Relay
    participant Queue as Local wake-up queue
    participant Worker
    API->>DB: BEGIN; INSERT task; INSERT outbox; COMMIT
    Relay->>DB: 查询到期 PENDING/DISPATCHED 事件
    Relay->>Queue: publish(taskId)
    Relay->>DB: DISPATCHED + redeliverAt 租约
    Queue->>Worker: taskId（允许重复）
    Worker->>DB: UPDATE task SET RUNNING WHERE status=QUEUED
    alt claim 成功
        Worker->>DB: 同事务标记该任务 Outbox=CONSUMED
        Worker->>Worker: 事务外调用模型和工具
    else claim 失败
        Worker->>Worker: 丢弃重复唤醒
    end
```

## 五条不变量

1. 一个新任务若提交成功，对应的首个 Outbox 事件也已提交；否则二者一起回滚。
2. `DISPATCHED` 不是永久成功，而是等待 Worker 确认的租约；到期仍未确认就重新投递。
3. Relay 可以重复发送，Worker 只能把一个 `QUEUED` 任务原子改成一次 `RUNNING`。
4. Worker claim 与 Outbox `CONSUMED` 在同一短事务内完成，不会出现“确认消息但没有取得任务”。
5. 模型和工具网络 IO 不持有数据库事务。

## 崩溃窗口矩阵

| 崩溃位置 | 数据状态 | 恢复方式 | 是否丢任务 |
|---|---|---|---|
| task 写入后、事务提交前 | task/outbox 均回滚 | 客户端用同一 requestId 重试 | 否 |
| 提交后、Relay 入队前 | Outbox=PENDING | Relay 下次扫描 | 否 |
| 入队后、标记 DISPATCHED 前 | Outbox=PENDING，队列可能已有消息 | 允许重复投递，原子 claim 去重 | 否 |
| DISPATCHED 后、Worker claim 前 | 带 redeliverAt 的租约 | 租约到期再次投递 | 否 |
| Worker claim 与确认事务中 | 两项一起提交或回滚 | 回滚后租约重投 | 否 |
| Worker claim 后、外部 IO 中进程退出 | task=RUNNING/WAITING，Outbox=CONSUMED | 单实例重启扫描，重排队并新增事件 | 否（单实例边界内） |
| 外部工具已产生副作用后进程退出 | 下游副作用可能已发生 | 下游必须支持 taskId/stepId 幂等键 | 本项目尚不能完全保证 |

## 为什么不直接上 RocketMQ

消息队列能持久化消息，但不能自动让“数据库写任务”和“发送消息”成为同一个原子动作。即使替换为 RocketMQ，仍要使用 Transactional Outbox 或事务消息。当前先用 H2 验证一致性协议，未来替换的只是 Relay 下游传输：

```text
当前：H2 Outbox -> LocalTaskQueue
生产：MySQL/PostgreSQL Outbox -> RocketMQ -> Worker consumer group
```

## 语义边界

准确说法是“至少一次投递 + 幂等消费入口”，不是全链路 exactly-once。

当前可证明：

- 重复 requestId 不重复创建任务；
- 重复事件只有一个 Worker claim 成功；
- Relay/队列瞬时失败不会丢掉数据库中的投递意图；
- 单实例进程重启可以恢复中断任务。
- 从 v0.1 升级时，启动恢复器会为没有活动事件的历史 `QUEUED` 任务补写 Outbox。

当前不能宣称：

- 多副本启动恢复安全；
- 外部有副作用工具恰好执行一次；
- H2 达到生产数据库的并发与高可用能力；
- 已接入 RocketMQ、Nacos 或 ACK。

## 如何验证

基础回归：

```powershell
mvn clean verify
```

Docker 强杀与恢复测试：

```powershell
mvn package -DskipTests
docker build -t agentflow-runtime:0.2.0 .
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify-restart-recovery.ps1
```

脚本会创建隔离的临时容器和临时 volume，让任务停在 `WAITING_MODEL`，对容器执行强制终止，再挂载同一数据盘启动。成功证据是同一 `taskId` 从 `WAITING_MODEL` 恢复为 `SUCCEEDED`，且 Outbox 显示已消费事件。脚本结束后只删除自己创建的容器和 volume。

生产演示 profile 对 H2 设置 `WRITE_DELAY=0`，让提交同步落盘，以便 `SIGKILL` 测试验证应用级恢复逻辑。该设置适合小规模演示，不代表 H2 已成为生产级高可用存储。

运行时观测：

```text
GET /api/v1/runtime/outbox
```

重点字段：`pendingEvents`、`dispatchedEvents`、`consumedEvents`、`failedEvents`、`totalDispatchAttempts`、`oldestOutstandingAgeMs`。

## 90 秒面试回答

> v0.1 在事务提交后把 taskId 放进内存队列，解决了读未提交，但提交和入队仍是双写：进程可能在两者之间退出。v0.2 用 Transactional Outbox，把任务和调度事件放在同一个数据库事务里。Relay 扫描到期事件并至少一次投递，`DISPATCHED` 是带期限的确认租约，不是永久成功；未被 Worker 确认会重投。重复是设计内行为，所以 Worker 用 `UPDATE ... WHERE status='QUEUED'` 原子 claim，并在同一事务里把 Outbox 标为 `CONSUMED`。模型和工具调用放在事务外。单实例异常退出时，启动恢复器会把中断状态重新排队。它不是全链路 exactly-once，外部有副作用工具仍需要 taskId/stepId 幂等键，多副本还要实例租约和心跳。

## 下一步生产化

1. H2 换 MySQL/PostgreSQL，并用 `SELECT ... FOR UPDATE SKIP LOCKED` 或原子状态更新实现多 Relay 抢占。
2. LocalTaskQueue 换 RocketMQ，保留数据库 Outbox 与消费者幂等。
3. 任务增加 `owner_id`、`lease_until`、heartbeat，替代单实例启动恢复。
4. 对外部工具传递 `taskId + step sequence + retryCount` 幂等键。
5. 增加死信状态、告警、积压年龄 SLO 和 OpenTelemetry 指标。
