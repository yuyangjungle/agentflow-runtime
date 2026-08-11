package com.agentflow.runtime.execution;

public class ModelClientException extends RuntimeException {

    private final String code;
    private final boolean retryable;
    private final Integer httpStatus;

    public ModelClientException(String code, String message, boolean retryable,
                                Integer httpStatus, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.retryable = retryable;
        this.httpStatus = httpStatus;
    }

    public String code() { return code; }
    public boolean retryable() { return retryable; }
    public Integer httpStatus() { return httpStatus; }
}
