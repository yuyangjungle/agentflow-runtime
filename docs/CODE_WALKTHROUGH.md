# AgentFlow Runtime 核心代码带读

## 第一章：任务如何进入系统

### 1. 请求入口

入口是 `TaskController#create`：

1. Spring 将 JSON 反序列化为 `CreateTaskRequest`。
2. `@Valid` 触发 Bean Validation。
3. Controller 把 HTTP DTO 转换为 `CreateTaskCommand`。
4. 缺省的 `maxSteps`、`timeoutSeconds` 和 `failureMode` 在边界层补齐。
5. 调用 `TaskApplicationService#create`。

`CreateTaskRequest` 使用 Java `record`，适合表示只有数据、没有可变业务状态的传输对象。`@NotBlank`、`@Size`、`@Min`、`@Max` 把无效输入挡在系统边界，领域对象内部仍会再次校验关键不变量，形成分层防御。

### 2. 为什么 WebFlux 中使用 boundedElastic

Controller 返回 `Mono`，但底层 `JdbcTemplate` 是阻塞 API。如果直接在 Netty event-loop 中执行 JDBC，少量慢查询就可能阻塞事件循环，拖慢其他请求。

代码使用：

```java
Mono.fromCallable(() -> taskService.create(command))
    .subscribeOn(Schedulers.boundedElastic());
```

含义是把阻塞调用放入有界弹性线程池。它是当前混合架构的隔离措施，不等于全链路响应式。生产化可以选择：

- 保留 Spring MVC + JDBC，架构更简单；或
- 使用 WebFlux + R2DBC，形成真正的非阻塞链路。

### 3. requestId 幂等

`taskId` 是服务端生成的任务主键；`requestId` 是客户端对一次业务请求提供的稳定标识。

第一次请求：

```text
requestId 不存在 -> 新建 task -> 返回 taskId
```

客户端超时后重试：

```text
requestId 已存在 -> 返回原 task -> 不重复创建
```

幂等由两层保证：

1. 应用层先执行 `findByRequestId`。
2. 数据库对 `request_id` 建立 `UNIQUE` 约束，作为最终防线。

并发请求可能同时查询到“不存在”，因此最终防线是数据库原生 `ON CONFLICT DO NOTHING`：赢家插入，输家按 `requestId` 回查同一个任务。只有真正插入任务的请求才会写 Outbox 事件。

### 4. 为什么要有 Repository 接口

`TaskApplicationService` 依赖的是 `TaskRepository` 接口，而不是 `JdbcTaskRepository` 实现。这样做的目的不是单纯增加文件，而是隔离业务编排与存储技术：

```text
TaskApplicationService -> TaskRepository <- JdbcTaskRepository
```

以后把 H2 换成 PostgreSQL、MySQL 或其他存储时，应用层不需要知道 SQL 细节；测试中也可以替换成 fake/mock repository。

同理，`TaskQueue` 隔离了本地 `ArrayBlockingQueue` 与未来的 RocketMQ/Kafka；可靠状态由 `OutboxRepository` 保留，而不是交给内存队列。

### 5. 为什么使用有界队列

`ArrayBlockingQueue` 容量为 1000。选择有界而不是无限队列，是为了建立背压边界：生产速度长期大于消费速度时，系统应明确拒绝或降级，而不是无限占用内存直至 OOM。

底层 `offer` 在队列满时立即失败。Relay 捕获失败、保留 Outbox `PENDING` 状态并指数退避；因此创建 API 不会因为瞬时内存队列满而丢失已接纳任务。生产环境还应补充：

- 返回明确的 429/503，而不是通用 500；
- 队列深度、拒绝次数、消费延迟指标；
- 优先级、公平性和租户限流；
- 使用持久化消息队列防止进程重启丢任务。

### 6. 状态机与领域对象

`AgentTask` 不是只有 getter/setter 的数据库对象。它在对象内部维护：

- 步数必须在 1 到 8 之间；
- 重试预算必须在 0 到 3 之间；
- 超时时间必须在 1 到 300 秒之间；
- 终态任务不能继续增加步骤；
- 状态只能沿允许的边迁移。

这叫把业务不变量放入领域对象，而不是散落在 Controller、Worker 和数据库代码中。

任务创建时经历：

```text
CREATED -> QUEUED
```

Worker 消费后继续驱动：

```text
QUEUED -> RUNNING -> WAITING_MODEL -> RUNNING -> WAITING_TOOL -> RUNNING
                               ^                                  |
                               |---------- next decision ----------|
WAITING_MODEL -> RUNNING -> SUCCEEDED（FINAL）
```

发生暂时故障时：

```text
RUNNING/WAITING_TOOL -> RETRYING -> QUEUED -> RUNNING
```

`SUCCEEDED`、`FAILED`、`CANCELLED` 都是不可逆终态。人工重放不复活旧任务；未来应创建新的 task/attempt，并保留原执行记录。

### 7. 有界 Agent loop

`ModelClient#decide` 每轮返回严格的 `AgentDecision`：调用白名单工具，或提交最终答案。`maxSteps` 统计工具调用次数，模型最多做 `maxSteps + 1` 次决策；预算耗尽后仍要求工具会落为 `STEP_BUDGET_EXCEEDED`。

成功工具步骤会持久化。Worker 在 retry 或重启恢复后从步骤表重建 `ToolObservation`，避免完全丢失已经获得的上下文。模型/工具调用仍位于数据库事务外，只有状态与步骤写入使用短事务。

当前不记录私有 chain-of-thought。trace 记录可审计的工具输入、观察、状态、耗时和最终答案；这是有界 action/observation loop，而不是无约束自治 Agent。

### 8. Transactional Outbox 如何关闭双写窗口

v0.2 创建流程是：

```text
BEGIN -> 插入 agent_task -> 插入 task_outbox -> COMMIT
                                               |
                                         Relay 独立投递
```

关键不变量：任务存在时一定有同事务提交的事件；事务回滚时二者都不存在。Relay 的投递允许重复：

- 入队后、标记 `DISPATCHED` 前崩溃：事件仍是 `PENDING`，下次再发；
- 标记 `DISPATCHED` 后、Worker claim 前崩溃：确认租约到期后再发；
- 同一事件被多个 Relay 发送：Worker 的条件更新只允许一个 claim 成功；
- Worker claim 后进程崩溃：单实例启动恢复器把中断任务改回 `QUEUED` 并新增事件。

这叫 at-least-once delivery + idempotent consumer，不要笼统宣称 exactly-once。外部工具调用如果有副作用，还必须把 `taskId/stepId` 作为下游幂等键。

### 9. 面试标准回答

#### 为什么需要 requestId，taskId 不够吗？

`taskId` 由服务端在创建时生成。客户端如果第一次请求超时，就不知道 taskId，再次提交会产生新任务。客户端提供稳定的 requestId，服务端通过唯一约束把多次提交映射到同一任务，从而实现创建接口幂等。

#### 队列满了怎么办？

当前 MVP 使用 `offer` 防止无限堆积导致 OOM。Relay 失败后通过 Outbox 退避重试；`/api/v1/runtime/outbox` 可以观察失败与积压。生产环境还应在入口限流，避免数据库积压无限增长。

#### `@Transactional` 能保证数据库和队列一致吗？

不能。它只能管理数据库事务，内存队列或消息中间件不自动参与同一个事务。本项目用同事务 Outbox 把“需要投递”先变成数据库事实，再在消费端原子 claim。

#### 为什么不用一个 Service 直接写完？

Controller 处理协议和输入边界，Application Service 编排用例，领域对象维护状态不变量，Repository/Queue 接口隔离基础设施。这样更容易测试、替换存储和演进消息系统。

### 10. 本章自测

不看答案，尝试口述：

1. `Mono.fromCallable` 和 `boundedElastic` 分别解决什么问题？
2. requestId 与 taskId 有什么区别？
3. 为什么“先查询 requestId”仍不能完全解决并发重复请求？
4. 为什么使用有界队列？队列满应该返回什么？
5. `@Transactional` 为什么不能保证数据库和队列原子性？
6. `AgentTask` 为什么不设计成只有 getter/setter 的普通对象？
7. 如果把本地队列换成 RocketMQ，哪些类应该改，哪些类不应该改？
8. `maxSteps` 如何阻止模型无限调用工具？重启后观察上下文从哪里恢复？
