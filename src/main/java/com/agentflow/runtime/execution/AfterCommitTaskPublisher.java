package com.agentflow.runtime.execution;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class AfterCommitTaskPublisher {

    private static final Logger log = LoggerFactory.getLogger(AfterCommitTaskPublisher.class);

    private final TaskQueue taskQueue;

    public AfterCommitTaskPublisher(TaskQueue taskQueue) {
        this.taskQueue = taskQueue;
    }

    public void publish(String taskId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            taskQueue.publish(taskId);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    taskQueue.publish(taskId);
                } catch (RuntimeException exception) {
                    log.error("Task was committed but local queue publication failed taskId={}", taskId, exception);
                }
            }
        });
    }
}
