package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;

@Component
public class WeatherTool implements Tool {

    @Override
    public String name() {
        return "weather";
    }

    @Override
    public String execute(String input) {
        return "杭州明天小雨，18-24摄氏度，降水概率70%";
    }
}
