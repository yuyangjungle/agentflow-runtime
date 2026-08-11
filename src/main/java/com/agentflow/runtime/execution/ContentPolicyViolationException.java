package com.agentflow.runtime.execution;

public class ContentPolicyViolationException extends RuntimeException {
    public ContentPolicyViolationException(String message) {
        super(message);
    }
}
