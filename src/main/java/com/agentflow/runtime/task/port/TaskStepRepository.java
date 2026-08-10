package com.agentflow.runtime.task.port;

import com.agentflow.runtime.task.domain.TaskStep;

import java.util.List;

public interface TaskStepRepository {

    TaskStep insert(TaskStep step);

    List<TaskStep> findByTaskId(String taskId);
}
