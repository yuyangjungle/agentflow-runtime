package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;

@Component
public class CalculatorTool implements Tool {

    @Override
    public String name() {
        return "calculator";
    }

    @Override
    public String execute(String input) {
        if (input.contains("17") && input.contains("23")) {
            return "391";
        }
        return "当前演示计算器仅支持预置算例 17 * 23";
    }
}
