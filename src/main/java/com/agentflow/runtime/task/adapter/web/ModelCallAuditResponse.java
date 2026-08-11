package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.execution.ModelCallAudit;

import java.time.Instant;

public record ModelCallAuditResponse(
        String callId,
        String modelName,
        String outcome,
        String decisionType,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        long durationMs,
        String errorCode,
        boolean retryable,
        Instant createdAt) {

    public static ModelCallAuditResponse from(ModelCallAudit audit) {
        return new ModelCallAuditResponse(audit.callId(), audit.modelName(), audit.outcome(),
                audit.decisionType(), audit.promptTokens(), audit.completionTokens(),
                audit.totalTokens(), audit.durationMs(), audit.errorCode(), audit.retryable(),
                audit.createdAt());
    }
}
