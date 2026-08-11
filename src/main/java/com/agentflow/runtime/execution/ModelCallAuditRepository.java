package com.agentflow.runtime.execution;

import java.util.List;

public interface ModelCallAuditRepository {
    ModelCallAudit insert(ModelCallAudit audit);
    List<ModelCallAudit> findByTaskId(String taskId);
}
