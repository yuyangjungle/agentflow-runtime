# Day Plan

## Gate 0：环境与规格

- [x] 磁盘空间不少于 10GB。
- [x] Java 和 Maven 可用。
- [x] Git 可用。
- [x] MVP 规格确认。

## Gate 1：工程骨架

- [x] Maven 编译成功。
- [x] Spring Boot 启动成功。
- [x] Health 接口通过。
- [x] 最小测试通过。

## Gate 2：任务领域

- [x] 领域对象。
- [x] 状态机及非法转换测试。
- [x] H2 表结构和 Repository。
- [x] 幂等创建任务。

## Gate 3：执行闭环

- [x] 本地队列。
- [x] Worker。
- [x] MockModel。
- [x] 天气和计算器工具。
- [x] 正常任务完成。

## Gate 4：可靠性

- [ ] 超时。
- [x] 有限重试。
- [x] 故障注入。
- [ ] 取消。
- [x] 错误轨迹。

## Gate 5：反馈闭环

- [x] 规则评测。
- [x] Bad Case。
- [x] Prompt 版本记录。

## Gate 6：演示与部署

- [ ] Swagger 演示。
- [x] Dockerfile。
- [x] Kubernetes 资源设计。
- [x] README 和面试问答。
- [x] 完整测试和三段演示。

## 降级规则

如果 Gate 3 尚未通过，不进入 Docker、Kubernetes、Nacos 或 RocketMQ。真实模型不稳定时使用 MockModel；Docker 后台不可用时直接本地运行。
