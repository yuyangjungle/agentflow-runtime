# AgentFlow Runtime 面试作战包

这套材料服务于“阿里云云原生中间件 / AI Agent 平台研发”面试。使用顺序不是从头背到尾，而是先建立一条稳定主线，再按面试官追问深挖。

## 今晚最小使用顺序

1. 先读 [`00_MORNING_HANDOFF.md`](00_MORNING_HANDOFF.md)，确认最终事实、演示和边界。
2. 读 [`01_PROJECT_PITCH.md`](01_PROJECT_PITCH.md)，练熟 30 秒和 2 分钟版本。
3. 按 [`02_DEMO_SCRIPT.md`](02_DEMO_SCRIPT.md) 实际演示一次。
4. 读 [`03_ARCHITECTURE_DEFENSE.md`](03_ARCHITECTURE_DEFENSE.md)，能解释 Outbox、原子 claim、重启恢复和边界。
5. 从 [`04_QUESTION_BANK.md`](04_QUESTION_BANK.md) 先练标记为“必会”的题。
6. 用 [`05_CODING_CRASH_COURSE.md`](05_CODING_CRASH_COURSE.md) 练最小 Java coding 生存线。
7. 面试前看 [`06_ONE_PAGE_CHEATSHEET.md`](06_ONE_PAGE_CHEATSHEET.md)。

## 文件说明

| 文件 | 用途 |
|---|---|
| `00_MORNING_HANDOFF.md` | 最终事实、60 分钟复习、演示、JD 映射与 PR 顺序 |
| `01_PROJECT_PITCH.md` | 30 秒、2 分钟、5 分钟项目介绍与简历表述 |
| `02_DEMO_SCRIPT.md` | 稳定演示、异常预案、每一步该讲什么 |
| `03_ARCHITECTURE_DEFENSE.md` | 设计取舍、可靠性语义、生产化边界 |
| `04_QUESTION_BANK.md` | 岗位高频追问与可口述答案 |
| `05_CODING_CRASH_COURSE.md` | Java 远程 coding 最小生存训练 |
| `06_ONE_PAGE_CHEATSHEET.md` | 面试前 10 分钟速记 |
| `07_RESUME_AND_HR.md` | 简历 bullet、行为面与诚实边界 |
| `08_MOCK_INTERVIEW.md` | 45 分钟模拟面试脚本与评分表 |
| `09_WORKER_LEASES_QA.md` | owner 租约、心跳、故障接管、fencing 与 exactly-once 边界 |

## 核心策略

你的优势不是假装自己已经是分布式系统专家，而是：

- 能从真实故障窗口出发定义问题；
- 能借助 AI 快速实现，但能解释关键代码和验证证据；
- 能区分“当前实现”“已验证事实”“生产演进方案”；
- 面对不会的问题，能拆解、建立假设、给验证方法。

绝对不要声称：已部署 ACK、已接入 RocketMQ/Nacos、已完成大规模压测、全链路 exactly-once、完整 ReAct、多副本高可用。这些都不是当前仓库事实。
