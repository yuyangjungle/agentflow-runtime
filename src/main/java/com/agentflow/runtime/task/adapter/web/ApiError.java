package com.agentflow.runtime.task.adapter.web;

import java.time.Instant;
import java.util.List;

public record ApiError(String code, String message, List<String> details, Instant timestamp) {
}
