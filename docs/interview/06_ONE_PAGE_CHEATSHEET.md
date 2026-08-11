# 面试前 10 分钟速记

## 项目一句话

Java Agent 长任务 Runtime：幂等接纳、同事务 Outbox、至少一次 Relay、原子 claim、短事务执行、重启恢复、trace 与评测。

## 主链路

```text
POST -> requestId -> task + outbox (one tx)
-> relay -> local wake-up queue
-> UPDATE WHERE QUEUED
-> model/tool outside tx
-> step/result/evaluation
```

## 五个关键词

- 双写窗口：DB commit 后、queue publish 前崩溃。
- Outbox：业务与事件同事务。
- At-least-once：重复是正常输入。
- Atomic claim：只有一个 `QUEUED -> RUNNING`。
- Lease recovery：未确认重投；多副本需 owner heartbeat。

## 证据

- 56 tests / 0 failures，含真实 PostgreSQL 17 与 Flyway 旧库升级测试。
- task + outbox 强制回滚测试。
- 8 路并发 claim 只有 1 个成功。
- queue full 指数退避。
- Docker：`WAITING_MODEL -> SIGKILL -> SUCCEEDED`。
- 2 个 dispatch event consumed。
- GitHub Actions Java 17 CI 通过。

## 边界

- 单实例，H2，本地队列。
- 有界 tool-action-observation 循环；不是开放式自治/反思/多智能体。
- 千问 HTTP 契约已验证；无 Key，未做真实调用。
- 没有真实 RocketMQ/Nacos/ACK。
- 外部副作用不是 exactly-once。
- WebFlux + JDBC，不是全链路 reactive。

## 生产化

共享 MySQL/PostgreSQL + RocketMQ + relay row claim + owner lease/heartbeat + idempotency key + DLQ + OTel/SLO + outbox archive。

## Kubernetes 速记

- Pod：最小调度单元。
- Deployment：副本/滚动更新。
- Service：稳定访问地址。
- readiness：是否接流量。
- liveness：是否重启。
- request：调度保证；limit：上限。
- ConfigMap 非敏感，Secret 仍需 RBAC/加密。

## Java 速记

- HashMap：O(1) 查询，非线程安全。
- ArrayBlockingQueue：有界背压。
- volatile：可见性，不保证 `++` 原子。
- CAS：条件更新，必要时带 version 防 ABA。
- IO 不放长事务。
- 中断要恢复 interrupt flag。

## 卡住时怎么说

> 我先确认边界并给一个正确的基础方案，再优化复杂度。

> 这个我没有实际用过。我先基于它要解决的问题推演设计，再说明我会用哪些指标和实验验证。

> 当前实现只保证 X，不保证 Y；生产上需要 Z。

## 两个反问

1. 团队当前 Agent Runtime 最难的问题更偏可靠性、Memory/Context，还是多租户调度？
2. 新人前三个月负责什么模块，最重要的评价指标是什么？
