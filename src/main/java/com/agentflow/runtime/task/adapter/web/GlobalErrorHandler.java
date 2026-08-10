package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.execution.TaskQueueFullException;
import com.agentflow.runtime.task.application.TaskNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;

import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalErrorHandler {

    @ExceptionHandler(TaskNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ApiError taskNotFound(TaskNotFoundException exception) {
        return new ApiError("TASK_NOT_FOUND", exception.getMessage(), List.of(), Instant.now());
    }

    @ExceptionHandler(TaskQueueFullException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ApiError taskQueueFull(TaskQueueFullException exception) {
        return new ApiError("TASK_QUEUE_FULL", exception.getMessage(),
                List.of("Retry later", "capacity=" + exception.capacity()), Instant.now());
    }

    @ExceptionHandler({WebExchangeBindException.class, MethodArgumentNotValidException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ApiError validation(Exception exception) {
        return new ApiError("VALIDATION_ERROR", "Request validation failed",
                List.of(exception.getMessage()), Instant.now());
    }
}
