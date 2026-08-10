# MVP Specification

## 1. 演示场景

用户提交：查询杭州明天天气，并根据天气生成出行建议。

系统应：

1. 创建唯一任务并立即返回 taskId。
2. Worker 异步取得任务。
3. Agent 选择天气工具。
4. 工具返回稳定的模拟天气数据。
5. Agent 生成含天气依据和建议的结果。
6. 系统保存完整步骤轨迹。
7. Evaluator 检查工具、必要信息、最大步骤和最终状态。

第二个演示场景启用一次性故障注入，第一次天气调用失败，任务有限重试后成功。

## 2. API

### POST /api/v1/tasks

输入字段：

- requestId：必填，幂等键。
- userId：必填。
- goal：必填。
- maxSteps：默认 4，范围 1-8。
- timeoutSeconds：默认 60，作为从任务创建时间开始计算的 wall-clock deadline。
- failureMode：可选，仅用于演示故障注入。

### GET /api/v1/tasks/{taskId}

返回任务状态、最终结果、错误、重试次数、模型、Prompt 版本和时间。

### GET /api/v1/tasks/{taskId}/steps

按序返回模型、工具和评测步骤。

### GET /api/v1/tasks/{taskId}/evaluation

返回规则评测结果和 Bad Case 原因。

### GET /actuator/health

用于健康检查。

## 3. 任务状态

- CREATED
- QUEUED
- RUNNING
- WAITING_MODEL
- WAITING_TOOL
- RETRYING
- SUCCEEDED
- FAILED
- CANCELLED

终态为 SUCCEEDED、FAILED、CANCELLED。

禁止任意状态跳转；状态转换必须集中验证并写测试。

## 4. 核心领域对象

### AgentTask

taskId、requestId、userId、goal、status、currentStep、maxSteps、retryCount、result、errorCode、promptVersion、modelName、createdAt、updatedAt、version。

### TaskStep

stepId、taskId、sequence、actionType、toolName、inputSummary、outputSummary、status、durationMs、retryCount、createdAt。

### EvaluationResult

taskId、passed、resultNotEmpty、requiredToolUsed、containsEvidence、containsAdvice、withinStepBudget、failureReasons、createdAt。

### BadCase

badCaseId、taskId、category、traceSnapshot、promptVersion、modelName、createdAt。

## 5. 平台端口

- TaskQueue：本地实现优先，未来替换 Redis Streams/RocketMQ。
- ModelClient：Mock 实现优先，后续接 AgentScope/DashScope。
- Tool：天气和计算器。
- PromptRegistry：本地版本优先，未来替换 Nacos。
- TaskRepository / StepRepository / EvaluationRepository：H2。

## 6. 可靠性规则

1. requestId 建立唯一约束。
2. Worker 执行前检查任务是否已经终态。
3. 只对明确的临时错误重试。
4. 最大自动重试次数为 2。
5. 工具参数必须校验。
6. 所有失败必须保存错误类型和步骤轨迹。
7. `FAILED` 是不可逆终态，不能静默重新入队。
8. 单个任务最多执行 maxSteps 次工具调用；模型在每轮返回 TOOL 或 FINAL，超过预算继续请求工具时进入 `STEP_BUDGET_EXCEEDED`。
9. 任务到达 timeoutSeconds deadline 后必须中断当前阶段并进入 FAILED。

取消和人工重放 API 尚未实现；`FAILED` 在当前状态机中是不可逆终态，未来重放应创建新的 task/attempt。

## 7. 评测规则

1. 最终结果非空。
2. 天气任务调用 weather 工具。
3. 输出包含天气依据。
4. 输出包含出行建议。
5. 步骤数不超过预算。
6. 最终状态为 SUCCEEDED。

## 8. 非功能目标

- 所有外部依赖都有本地稳定替代。
- Controller 不直接访问 Repository。
- 日志至少包含 taskId、stepId、status、durationMs 和 retryCount。
- 不使用 Thread.sleep 作为正常调度机制。
- 不吞异常。
- 不在日志或仓库保存 API Key。
