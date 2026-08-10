# 架构答辩手册

## 一张图记住主链路

```text
HTTP POST
  -> requestId 幂等
  -> [同一 DB 事务] agent_task + task_outbox
  -> OutboxRelay 扫描到期事件
  -> LocalTaskQueue（可丢、可重复的唤醒提示）
  -> Worker: UPDATE ... WHERE status = QUEUED
  -> [事务外] Model / Tool IO
  -> [短事务] step + task state
  -> Evaluator -> evaluation_result / bad_case
```

## 为什么 API 不同步执行 Agent

模型和工具具有高延迟、长尾、限流、超时和重试。同步执行会让 HTTP 连接生命周期与任务生命周期绑定；客户端断开后，服务端是否继续执行、如何返回结果、如何重试都变复杂。先持久化再异步执行使接纳、执行、查询、恢复和扩缩容解耦。

代价是：

- 客户端需要轮询或未来使用回调/SSE；
- 引入任务状态与消息一致性；
- 必须处理重复投递和恢复。

## 为什么 afterCommit 仍不够

`afterCommit` 解决：Worker 不会在数据库提交前拿到 taskId 并查不到任务。

它不解决：

```text
DB COMMIT 成功 ---- 进程崩溃 ---- queue.publish 尚未执行
```

事务无法回滚，因为已经提交；内存队列也不会自动恢复。因此要把“需要发送”本身作为同事务数据库记录，也就是 Outbox。

## Outbox 的状态语义

### PENDING

事件等待投递，或上次投递失败后等待退避时间。

### DISPATCHED

事件已写入唤醒队列，但 Worker 尚未确认。`next_attempt_at` 是确认租约截止时间。到期仍未 `CONSUMED`，Relay 会重发。

### CONSUMED

某个 Worker 已成功把任务从 `QUEUED` 原子改为 `RUNNING`，并在同一事务确认该任务的活动事件。

`CONSUMED` 不等于任务 `SUCCEEDED`。它只代表任务执行权已经被领取。

## 为什么允许重复

分布式系统中，发送方很难同时确定“对方没收到”与“对方收到但确认丢了”。为了不丢，通常选择 at-least-once，于是重复不可避免。正确设计不是消灭所有重复，而是：

1. 消息携带稳定业务标识；
2. 消费者用状态/幂等表原子判断；
3. 外部副作用继续传递幂等键。

本项目的稳定标识是 `taskId`；入口 CAS 是：

```sql
UPDATE agent_task
   SET status = 'RUNNING', updated_at = ?
 WHERE task_id = ? AND status = 'QUEUED';
```

影响 1 行代表 claim 成功；0 行代表消息重复、状态不允许或任务不存在。

## 为什么 claim 与 ack 同事务

如果先 ack 再 claim：进程在中间崩溃，事件已消费但任务无人执行。

如果先 claim 再单独 ack：进程在中间崩溃，事件会重投，但任务已 `RUNNING`；重复 Worker claim 失败。它不会重复执行，但事件可能不断重投，直到恢复逻辑处理。

同事务让“取得执行权”和“确认调度事件”一起成功或一起回滚，状态更干净。

## 为什么外部 IO 不放在事务里

模型调用可能数秒到数十秒。长事务会：

- 长时间占用连接池连接；
- 延长锁持有时间；
- 放大死锁和回滚成本；
- 让数据库吞吐被外部服务长尾拖垮。

因此 Worker 模式是：短事务 claim → 事务外 IO → 短事务保存结果。

代价是外部调用与结果保存之间存在崩溃窗口，所以带副作用工具必须幂等。不能用一个超长数据库事务假装解决跨系统一致性。

## 重启恢复为什么目前只能单实例

当前 `ApplicationReadyEvent` 会把所有 `RUNNING/WAITING/RETRYING` 改回 `QUEUED`。单实例重启时，这些任务确实来自已死亡的旧进程。

多副本场景中，新实例启动时，其他实例可能仍在合法执行。如果无条件重排队，会抢走活任务。因此生产需要：

```text
owner_id
lease_until
last_heartbeat_at
attempt_id
```

只有 `lease_until < now` 的任务才能被恢复，更新仍需条件 CAS。

## 为什么 H2 生产演示设置 WRITE_DELAY=0

Docker `SIGKILL` 会跳过 JVM 正常关闭。H2 默认可能延迟刷盘，使应用逻辑正确但强杀证据受到存储缓冲影响。演示 profile 使用同步写盘，让事务提交在测试中真正可恢复。代价是写延迟增加；这不代表 H2 适合生产高可用。

## 本地队列满了会怎样

`ArrayBlockingQueue.offer` 失败，Relay 捕获异常：

1. Outbox 保持 `PENDING`；
2. `attempt_count + 1`；
3. 保存 `last_error`；
4. 指数退避，最大 5 秒；
5. 下次扫描重试。

创建 API 已经完成可靠接纳，不因为瞬时内存队列满而丢任务。但数据库积压仍可能无限增长，所以生产上还需入口限流、租户配额、积压年龄告警和死信策略。

## requestId 与 taskId

- `requestId`：客户端生成，用于“创建请求重试不重复创建”。
- `taskId`：服务端任务主键，用于查询、消息和 trace 关联。

应用层先查 requestId 是优化；数据库 `UNIQUE` + `ON CONFLICT DO NOTHING` 是并发最终防线。只有实际插入 task 的请求才写首个 Outbox。

## 状态机怎么讲

主路径：

```text
CREATED -> QUEUED -> RUNNING -> WAITING_TOOL -> RUNNING
                   -> WAITING_MODEL -> RUNNING -> SUCCEEDED
```

暂时失败：

```text
RUNNING/WAITING -> RETRYING -> QUEUED -> 新 Outbox -> RUNNING
```

终态：`SUCCEEDED / FAILED / CANCELLED` 不可逆。人工重放应该创建新 attempt，而不是偷偷复活旧执行记录。

## 当前性能瓶颈

1. JDBC 是阻塞式，虽然 Controller 放到 boundedElastic，但并非全链路 reactive。
2. Scheduler 当前单线程轮询，Worker 并行度受轮询与外部执行线程池限制。
3. H2 单机存储不是共享数据库。
4. Outbox 查询没有多 Relay row claim，多个 Relay 会重复发送；正确性可接受，效率不高。
5. 每次状态变化多次单行 SQL，未批处理。
6. `task_outbox` 无归档清理，会持续增长。

## 生产映射

| 当前 | 生产 |
|---|---|
| H2 | MySQL/PostgreSQL/RDS |
| task_outbox | 同库 Outbox + 分区/归档 |
| LocalTaskQueue | RocketMQ consumer group |
| Scheduled Relay | 多实例 Relay + SKIP LOCKED/CAS |
| 启动全量恢复 | owner lease + heartbeat scanner |
| 本地 Prompt Registry | Nacos/配置中心/AI Registry |
| Direct ModelClient | Higress/MSE AI Gateway |
| 结构化日志 | OpenTelemetry + SLS/Prometheus |
| 单 Deployment | API/Relay/Worker 独立扩缩容 |

## 绝不能混淆的概念

- 消息投递成功 ≠ 业务执行成功。
- `CONSUMED` ≠ `SUCCEEDED`。
- at-least-once + 幂等 ≠ 所有副作用 exactly-once。
- HTTP 200/201 ≠ Agent 已完成，只代表请求处理/任务接纳。
- 有 Kubernetes YAML ≠ 已成功部署 Kubernetes。
- WebFlux Controller ≠ 全链路非阻塞。
