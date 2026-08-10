package com.agentflow.runtime.prompt;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class LocalPromptRegistry implements PromptRegistry {
    private final Map<String, PromptDefinition> prompts = new LinkedHashMap<>();

    public LocalPromptRegistry() {
        register(new PromptDefinition("travel-agent", "1.0.0", "使用工具结果回答用户问题。", false));
        register(new PromptDefinition("travel-agent", "1.1.0", "必须写出天气依据，并给出可执行的出行建议。", true));
    }

    public PromptDefinition required(String qualifiedVersion) {
        PromptDefinition prompt = prompts.get(qualifiedVersion);
        if (prompt == null) throw new IllegalArgumentException("Unknown prompt version: " + qualifiedVersion);
        return prompt;
    }

    public PromptDefinition active(String name) {
        return prompts.values().stream().filter(p -> p.name().equals(name) && p.active()).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No active prompt: " + name));
    }

    public List<PromptDefinition> list() { return List.copyOf(prompts.values()); }
    private void register(PromptDefinition prompt) { prompts.put(prompt.qualifiedVersion(), prompt); }
}
