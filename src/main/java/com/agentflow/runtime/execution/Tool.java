package com.agentflow.runtime.execution;

public interface Tool {

    String name();

    String execute(String input);
}
