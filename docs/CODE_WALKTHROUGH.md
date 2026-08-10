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

当前缺口：两个并发请求可能同时查询到“不存在”，随后其中一个插入成功，另一个触发唯一约束异常。生产实现需要捕获 duplicate-key 异常并回查原任务，或者使用数据库原生 upsert。

### 4. 为什么要有 Repository 接口

`TaskApplicationService` 依赖的是 `TaskRepository` 接口，而不是 `JdbcTaskRepository` 实现。这样做的目的不是单纯增加文件，而是隔离业务编排与存储技术：

```text
TaskApplicationService -> TaskRepository <- JdbcTaskRepository
```

以后把 H2 换成 PostgreSQL、MySQL 或其他存储时，应用层不需要知道 SQL 细节；测试中也可以替换成 fake/mock repository。

同理，`TaskQueue` 隔离了本地 `ArrayBlockingQueue` 与未来的 RocketMQ/Kafka。

### 5. 为什么使用有界队列

`ArrayBlockingQueue` 容量为 1000。选择有界而不是无限队列，是为了建立背压边界：生产速度长期大于消费速度时，系统应明确拒绝或降级，而不是无限占用内存直至 OOM。

当前 `offer` 在队列满时立即失败。生产环境还应补充：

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
QUEUED -> RUNNING -> WAITING_MODEL -> RUNNING
        -> WAITING_TOOL -> RUNNING -> SUCCEEDED
```

发生暂时故障时：

```text
RUNNING/WAITING_TOOL -> RETRYING -> QUEUED -> RUNNING
```

当前状态语义有一个值得讨论的边界：`FAILED` 被 `isTerminal()` 视为终态，但状态图又允许 `FAILED -> QUEUED`，表示可以人工重放。更严谨的实现可以区分“本次执行终态”和“任务生命周期绝对终态”，或增加独立的 replay 命令与 execution attempt。

### 7. 数据库与队列双写问题

当前创建流程是：

```text
插入数据库 -> 发布到内存队列 -> 提交数据库事务
```

这两种资源不共享一个事务，因此可能出现：

- 入队成功，但数据库提交失败：Worker 拿到不存在的任务；
- 数据库提交成功，但进程在入队前崩溃：任务永久停留在 QUEUED；
- Worker 在事务提交前消费：暂时查不到任务。

生产方案是 Transactional Outbox：在同一个数据库事务中写入任务和 outbox 事件，独立发布器再把 outbox 可靠投递到 RocketMQ；消费者按 `taskId` 和状态做幂等处理。

### 8. 面试标准回答

#### 为什么需要 requestId，taskId 不够吗？

`taskId` 由服务端在创建时生成。客户端如果第一次请求超时，就不知道 taskId，再次提交会产生新任务。客户端提供稳定的 requestId，服务端通过唯一约束把多次提交映射到同一任务，从而实现创建接口幂等。

#### 队列满了怎么办？

当前 MVP 使用 `offer` 快速失败，防止无限堆积导致 OOM。生产环境会返回可识别的 429/503，记录拒绝指标，并在网关做限流；消息持久化则由 RocketMQ/Kafka 承担。

#### `@Transactional` 能保证数据库和队列一致吗？

不能。它只能管理数据库事务，内存队列或消息中间件不自动参与同一个事务。生产上会使用 Outbox 或事务消息，并在消费端保证幂等。

#### 为什么不用一个 Service 直接写完？

Controller 处理协议和输入边界，Application Service 编排用例，领域对象维护状态不变量，Repository/Queue 接口隔离基础设施。这样更容易测试、替换存储和演进消息系统。

### 9. 本章自测

不看答案，尝试口述：

1. `Mono.fromCallable` 和 `boundedElastic` 分别解决什么问题？
2. requestId 与 taskId 有什么区别？
3. 为什么“先查询 requestId”仍不能完全解决并发重复请求？
4. 为什么使用有界队列？队列满应该返回什么？
5. `@Transactional` 为什么不能保证数据库和队列原子性？
6. `AgentTask` 为什么不设计成只有 getter/setter 的普通对象？
7. 如果把本地队列换成 RocketMQ，哪些类应该改，哪些类不应该改？
