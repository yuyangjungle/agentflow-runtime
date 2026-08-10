package com.agentflow.runtime.execution;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AfterCommitTaskPublisherTest {

    @AfterEach
    void clearTransactionContext() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void publishesImmediatelyOutsideATransaction() {
        TaskQueue queue = mock(TaskQueue.class);
        AfterCommitTaskPublisher publisher = new AfterCommitTaskPublisher(queue);

        publisher.publish("task-1");

        verify(queue).publish("task-1");
    }

    @Test
    void defersPublicationUntilTheDatabaseTransactionCommits() {
        TaskQueue queue = mock(TaskQueue.class);
        AfterCommitTaskPublisher publisher = new AfterCommitTaskPublisher(queue);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        publisher.publish("task-1");
        verifyNoInteractions(queue);

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        verify(queue).publish("task-1");
    }
}
